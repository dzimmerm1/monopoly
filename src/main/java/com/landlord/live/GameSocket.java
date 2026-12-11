package com.landlord.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.landlord.rules.Command;
import com.landlord.rules.RejectedException;
import com.landlord.session.GameRegistry;
import com.landlord.session.GameSession;
import com.landlord.session.Seat;
import com.landlord.session.Update;
import io.quarkus.websockets.next.CloseReason;
import io.quarkus.websockets.next.HandshakeRequest;
import io.quarkus.websockets.next.OnClose;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.UserData.TypedKey;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.WebSocketConnection;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.time.InstantSource;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * A phone's live connection to one game. The seat cookie proves who it is; every text message is one
 * command. The callbacks return {@code void}, so WebSockets Next runs them on worker threads, where waiting
 * briefly for the game's lock is fine.
 */
@WebSocket(path = "/ws/games/{code}")
public class GameSocket {

    private static final Logger LOG = Logger.getLogger(GameSocket.class);

    static final String COOKIE_PREFIX = "ll_seat_";
    static final CloseReason NOT_A_PLAYER = new CloseReason(4401, "not a player in this game");
    static final CloseReason NOT_STARTED = new CloseReason(4409, "the game hasn't started");
    static final String UNKNOWN_MESSAGE = "unknown message";
    static final String SOMETHING_WENT_WRONG = "something went wrong";

    static final TypedKey<String> CODE = TypedKey.forString("ll.code");
    static final TypedKey<String> PLAYER = TypedKey.forString("ll.player");
    static final TypedKey<String> TOKEN = TypedKey.forString("ll.token");

    @Inject
    GameRegistry registry;

    @Inject
    Broadcaster broadcaster;

    @Inject
    ObjectMapper mapper;

    @Inject
    InstantSource clock;

    @OnOpen
    public void onOpen(WebSocketConnection connection) {
        String code = connection.pathParam("code").toUpperCase(Locale.ROOT);
        String token = seatToken(connection.handshakeRequest(), code);
        Optional<GameSession> session = registry.find(code);
        Optional<Seat> seat = token == null ? Optional.empty() : registry.seat(code, token);
        if (session.isEmpty() || seat.isEmpty()) {
            close(connection, NOT_A_PLAYER);
            return;
        }
        if (session.get().status() == GameSession.Status.LOBBY) {
            close(connection, NOT_STARTED);
            return;
        }
        connection.userData().put(CODE, code);
        connection.userData().put(PLAYER, seat.get().id().value());
        connection.userData().put(TOKEN, token);
        broadcaster.join(session.get(), seat.get().id(), connection);
    }

    @OnTextMessage
    public void onMessage(WebSocketConnection connection, String text) {
        String code = connection.userData().get(CODE);
        if (code == null) {
            return; // refused at open, and closing
        }
        Optional<GameSession> session = registry.find(code);
        if (session.isEmpty()) {
            close(connection, Broadcaster.GAME_GONE);
            return;
        }
        Command command;
        try {
            command = mapper.readValue(text, ClientMessage.class).toCommand();
        } catch (Exception e) {
            LOG.debugf("unreadable message from %s: %s", connection.userData().get(PLAYER), e.toString());
            broadcaster.reject(connection, UNKNOWN_MESSAGE);
            return;
        }
        Update update;
        try {
            update = session.get().command(connection.userData().get(TOKEN), command, clock.instant());
        } catch (RejectedException e) {
            broadcaster.reject(connection, e.rejected().reason());
            return;
        } catch (RuntimeException e) {
            // A bug or a malformed value the engine didn't expect: refuse it and keep the socket open.
            LOG.errorf(e, "command %s from %s in game %s failed", command, connection.userData().get(PLAYER), code);
            broadcaster.reject(connection, SOMETHING_WENT_WRONG);
            return;
        }
        broadcaster.publish(session.get(), update);
    }

    @OnClose
    public void onClose(WebSocketConnection connection) {
        String code = connection.userData().get(CODE);
        if (code != null) {
            broadcaster.leave(code, registry.find(code).orElse(null), connection);
        }
    }

    /** The token from the {@code ll_seat_<CODE>} cookie, or null. */
    static String seatToken(HandshakeRequest request, String code) {
        String name = COOKIE_PREFIX + code;
        List<String> headers = request.headers("Cookie");
        if (headers == null) {
            return null;
        }
        for (String header : headers) {
            for (String part : header.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0 && part.substring(0, eq).trim().equals(name)) {
                    String value = part.substring(eq + 1).trim();
                    return value.isEmpty() ? null : value;
                }
            }
        }
        return null;
    }

    private static void close(WebSocketConnection connection, CloseReason reason) {
        connection.close(reason).subscribe().with(
                ok -> { },
                failure -> LOG.debugf("close of %s failed: %s", connection.id(), failure.toString()));
    }
}
