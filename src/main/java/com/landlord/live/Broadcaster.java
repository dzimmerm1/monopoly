package com.landlord.live;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.landlord.rules.Event;
import com.landlord.rules.PlayerId;
import com.landlord.session.BoardView;
import com.landlord.session.GameFactory;
import com.landlord.session.GameSession;
import com.landlord.session.PlayerView;
import com.landlord.session.Update;
import io.quarkus.websockets.next.CloseReason;
import io.quarkus.websockets.next.WebSocketConnection;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps track of each game's open sockets and sends every one of them its own player's view.
 *
 * <p>Views are built through {@link GameSession#viewFor}, which holds the session lock only while it reads
 * the game. JSON is written after that, and sockets are written last with the non-blocking
 * {@code sendText}, so a slow phone never holds up a game. Publishes to one game run one at a time. A player with several open sockets (two tabs)
 * counts as connected until the last one closes.
 */
@ApplicationScoped
public class Broadcaster {

    private static final Logger LOG = Logger.getLogger(Broadcaster.class);

    static final CloseReason REMOVED = new CloseReason(4403, ServerMessage.Removed.TEXT);
    static final CloseReason GAME_GONE = new CloseReason(4404, "this game has ended");

    @Inject
    ObjectMapper mapper;

    @Inject
    InstantSource clock;

    @Inject
    GameFactory factory;

    /** Open sockets per invite code, keyed by connection id. Each map is also the lock for its game's sockets. */
    private final Map<String, Map<String, Member>> games = new ConcurrentHashMap<>();
    private volatile BoardView board;

    /** One open socket and the player it speaks for. */
    private static final class Member {
        final WebSocketConnection connection;
        final PlayerId player;
        long lastVersion = -1;
        boolean removed;

        Member(WebSocketConnection connection, PlayerId player) {
            this.connection = connection;
            this.player = player;
        }
    }

    /**
     * Welcomes a newly opened socket, then sends it the current view. A player's first socket marks them
     * connected, and everyone gets a fresh view showing it.
     */
    public void join(GameSession s, PlayerId player, WebSocketConnection connection) {
        send(connection, json(new ServerMessage.Welcome(player, board())));
        Member member = new Member(connection, player);
        Map<String, Member> members = games.computeIfAbsent(s.code(), k -> new ConcurrentHashMap<>());
        boolean first;
        synchronized (members) {
            first = members.values().stream().noneMatch(m -> m.player.equals(player));
            members.put(connection.id(), member);
            if (first) {
                s.noteConnected(player, true);
            }
        }
        if (first) {
            publish(s, List.of(), List.of(), Set.of());
        } else {
            PlayerView view = s.viewFor(player, s.connected(), clock.instant());
            sendView(member, view.version(), json(new ServerMessage.View(view, List.of(), List.of())));
        }
    }

    /** Forgets a closed socket. When it was the player's last one, everyone sees them as away. */
    public void leave(String code, GameSession s, WebSocketConnection connection) {
        Map<String, Member> members = games.get(code);
        if (members == null) {
            return;
        }
        boolean last;
        synchronized (members) {
            Member gone = members.remove(connection.id());
            if (gone == null) {
                return;
            }
            last = members.values().stream().noneMatch(m -> m.player.equals(gone.player));
            if (last && s != null) {
                s.noteConnected(gone.player, false);
            }
        }
        if (last && s != null) {
            publish(s, List.of(), List.of(), Set.of());
        }
    }

    /** Sends every open socket of the game its own view of the update. Removed players are told and closed. */
    public void publish(GameSession s, Update u) {
        publish(s, u.events(), u.notices(), u.removed());
    }

    /** Tells only this socket why its command was refused. */
    public void reject(WebSocketConnection connection, String reason) {
        send(connection, json(new ServerMessage.Rejected(reason)));
    }

    /** Closes the sockets of games the registry no longer holds. */
    public void closeGamesNotIn(Set<String> liveCodes) {
        for (String code : List.copyOf(games.keySet())) {
            if (!liveCodes.contains(code)) {
                Map<String, Member> members = games.remove(code);
                if (members != null) {
                    members.values().forEach(m -> close(m.connection, GAME_GONE));
                }
            }
        }
    }

    private void publish(GameSession s, List<Event> events, List<String> notices, Set<PlayerId> removed) {
        Map<String, Member> members = games.get(s.code());
        if (members == null) {
            return;
        }
        // One publish at a time per game, from building the views to handing them to the sockets, so every
        // socket gets every publish (with its events) in version order. Sends don't block, so holding the
        // monitor is brief. Lock order: this monitor, then the session lock (inside viewFor and connected).
        synchronized (members) {
            publishLocked(s, new ArrayList<>(members.values()), events, notices, removed);
        }
    }

    private void publishLocked(GameSession s, List<Member> targets, List<Event> events, List<String> notices,
                               Set<PlayerId> removed) {
        if (targets.isEmpty()) {
            return;
        }

        // Build everything first: views (each briefly under the session lock), then JSON. No I/O yet.
        Set<PlayerId> connected = s.connected();
        Instant now = clock.instant();
        List<Map<String, Object>> eventJson = EventJson.of(events);
        Map<PlayerId, PlayerView> views = new HashMap<>();
        Map<PlayerId, String> texts = new HashMap<>();
        List<Member> toRemove = new ArrayList<>();
        List<Member> toView = new ArrayList<>();
        for (Member m : targets) {
            if (removed.contains(m.player) || m.removed) {
                toRemove.add(m);
                continue;
            }
            toView.add(m);
            if (!views.containsKey(m.player)) {
                PlayerView view = s.viewFor(m.player, connected, now);
                views.put(m.player, view);
                texts.put(m.player, json(new ServerMessage.View(view, eventJson, notices)));
            }
        }
        String removedText = toRemove.isEmpty() ? null : json(new ServerMessage.Removed());

        // Then send, without waiting on any socket.
        for (Member m : toRemove) {
            boolean firstNotice;
            synchronized (m) {
                firstNotice = !m.removed;
                m.removed = true;
            }
            if (firstNotice) {
                send(m.connection, removedText);
                close(m.connection, REMOVED);
            }
        }
        for (Member m : toView) {
            sendView(m, views.get(m.player).version(), texts.get(m.player));
        }
    }

    /** Sends a view unless this socket already has a newer one (a reconnect's first view can race a publish). */
    private void sendView(Member m, long version, String text) {
        synchronized (m) {
            if (m.removed || version < m.lastVersion) {
                return;
            }
            m.lastVersion = version;
            send(m.connection, text);
        }
    }

    private void send(WebSocketConnection connection, String text) {
        connection.sendText(text).subscribe().with(
                ok -> { },
                failure -> LOG.debugf("send to %s failed: %s", connection.id(), failure.toString()));
    }

    private void close(WebSocketConnection connection, CloseReason reason) {
        connection.close(reason).subscribe().with(
                ok -> { },
                failure -> LOG.debugf("close of %s failed: %s", connection.id(), failure.toString()));
    }

    private BoardView board() {
        BoardView b = board;
        if (b == null) {
            b = BoardView.of(factory.board());
            board = b;
        }
        return b;
    }

    String json(Object message) {
        try {
            return mapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("can't write " + message.getClass().getSimpleName(), e);
        }
    }
}
