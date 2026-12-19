package com.landlord.session;

import com.landlord.rules.Command;
import com.landlord.rules.Event;
import com.landlord.rules.Game;
import com.landlord.rules.Outcome;
import com.landlord.rules.Pawn;
import com.landlord.rules.Phase;
import com.landlord.rules.PlayerId;
import com.landlord.rules.PlayerStatus;
import com.landlord.rules.RejectedException;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/** One game from lobby to finish: seats, tokens and, after the start, the engine. */
public class GameSession {

    public enum Status { LOBBY, PLAYING, OVER }

    private static final int MAX_PLAYERS = 6;
    private static final int MIN_PLAYERS = 2;
    private static final int MAX_NICKNAME = 16;
    private static final int RECENT_NOTICES = 20;

    private final ReentrantLock lock = new ReentrantLock();
    private final String code;
    private final GameFactory factory;
    private final SeatTokens tokens;
    private final List<Seat> seats = new ArrayList<>();
    private int nextId = 1;
    private PlayerId host;
    private Game game;
    private Instant lastActivity;
    private long version;
    private final Deque<String> notices = new ArrayDeque<>();
    private final Set<PlayerId> connected = new HashSet<>();

    public GameSession(String code, GameFactory factory, SeatTokens tokens, Instant now) {
        this.code = code;
        this.factory = factory;
        this.tokens = tokens;
        this.lastActivity = now;
    }

    public Seat join(String nickname, Pawn pawn, Instant now) {
        lock.lock();
        try {
            if (game != null) {
                throw new JoinException("This game has already started.");
            }
            if (seats.size() >= MAX_PLAYERS) {
                throw new JoinException("This game is full.");
            }
            String name = nickname == null ? "" : nickname.trim();
            if (name.isEmpty() || name.length() > MAX_NICKNAME) {
                throw new JoinException("Nicknames are 1 to 16 characters.");
            }
            if (pawn == null) {
                throw new JoinException("Pick an icon.");
            }
            if (seats.stream().anyMatch(s -> s.nickname().equalsIgnoreCase(name))) {
                throw new JoinException("That nickname is taken.");
            }
            if (seats.stream().anyMatch(s -> s.pawn() == pawn)) {
                throw new JoinException("That icon is taken.");
            }
            Seat seat = new Seat(new PlayerId("p" + nextId++), name, pawn, tokens.next());
            seats.add(seat);
            if (host == null) {
                host = seat.id();
            }
            touch(now);
            return seat;
        } finally {
            lock.unlock();
        }
    }

    public void removeFromLobby(String hostToken, PlayerId who, Instant now) {
        lock.lock();
        try {
            requireHost(hostToken);
            if (game != null) {
                throw new JoinException("This game has already started.");
            }
            if (who.equals(host)) {
                throw new JoinException("The host can't be removed.");
            }
            if (!seats.removeIf(s -> s.id().equals(who))) {
                throw new JoinException("That player isn't in the lobby.");
            }
            touch(now);
        } finally {
            lock.unlock();
        }
    }

    public void start(String hostToken, Instant now) {
        lock.lock();
        try {
            requireHost(hostToken);
            if (game != null) {
                throw new JoinException("This game has already started.");
            }
            if (seats.size() < MIN_PLAYERS) {
                throw new JoinException("You need at least 2 players to start.");
            }
            List<Seat> order = new ArrayList<>(seats);
            Collections.shuffle(order, factory.random());
            List<Game.NewPlayer> players = order.stream()
                    .map(s -> new Game.NewPlayer(s.id(), s.nickname(), s.pawn()))
                    .toList();
            game = Game.start(factory.board(), factory.decks(), players, host,
                    factory.dice(), factory.shuffler(), now);
            List<String> names = order.stream().map(Seat::nickname).toList();
            notices.addLast("Turn order: " + String.join(", ", names) + ". " + names.get(0) + " goes first.");
            touch(now);
        } finally {
            lock.unlock();
        }
    }

    public String code() {
        return code;
    }

    public Status status() {
        lock.lock();
        try {
            if (game == null) {
                return Status.LOBBY;
            }
            return game.phase() == Phase.GAME_OVER ? Status.OVER : Status.PLAYING;
        } finally {
            lock.unlock();
        }
    }

    public List<LobbySeatView> lobby() {
        lock.lock();
        try {
            return seats.stream()
                    .map(s -> new LobbySeatView(s.id(), s.nickname(), s.pawn(), s.id().equals(host)))
                    .toList();
        } finally {
            lock.unlock();
        }
    }

    public Set<Pawn> takenPawns() {
        lock.lock();
        try {
            Set<Pawn> taken = EnumSet.noneOf(Pawn.class);
            seats.forEach(s -> taken.add(s.pawn()));
            return taken;
        } finally {
            lock.unlock();
        }
    }

    public Optional<Seat> seatByToken(String token) {
        lock.lock();
        try {
            if (token == null) {
                return Optional.empty();
            }
            return seats.stream().filter(s -> s.token().equals(token)).findFirst();
        } finally {
            lock.unlock();
        }
    }

    public PlayerId host() {
        lock.lock();
        try {
            return game != null ? game.host() : host;
        } finally {
            lock.unlock();
        }
    }

    public Instant lastActivity() {
        lock.lock();
        try {
            return lastActivity;
        } finally {
            lock.unlock();
        }
    }

    public long version() {
        lock.lock();
        try {
            return version;
        } finally {
            lock.unlock();
        }
    }

    public Optional<Game> game() {
        lock.lock();
        try {
            return Optional.ofNullable(game);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Applies one player's command. A refusal throws {@link RejectedException} and changes nothing: not the
     * version, not the activity time. An accepted command always bumps the version, even a Touch with no events.
     */
    public Update command(String token, Command c, Instant now) {
        lock.lock();
        try {
            if (game == null) {
                throw new RejectedException("the game hasn't started");
            }
            Seat seat = seatByToken(token).orElseThrow(() -> new RejectedException("not a player in this game"));
            if (isRemoved(seat.id())) {
                throw new RejectedException("You were removed from the game");
            }
            Outcome outcome = game.apply(seat.id(), c, now);
            return record(outcome, true, now);
        } finally {
            lock.unlock();
        }
    }

    /** Handles timeouts. Only a tick that produced events counts as a change. */
    public Update tick(Instant now) {
        lock.lock();
        try {
            if (game == null) {
                return new Update(version, List.of(), List.of(), Set.of(), false);
            }
            Outcome outcome = game.tick(now);
            return record(outcome, !outcome.events().isEmpty(), now);
        } finally {
            lock.unlock();
        }
    }

    /** One player's view, built from the locked state. */
    public PlayerView viewFor(PlayerId id, Set<PlayerId> connected, Instant now) {
        lock.lock();
        try {
            if (game == null) {
                throw new IllegalStateException("the game hasn't started");
            }
            return ViewBuilder.build(this, game, id, connected, now);
        } finally {
            lock.unlock();
        }
    }

    /** Remembers who has a live connection. Bumps the version, since the views show it. */
    public void noteConnected(PlayerId id, boolean isConnected) {
        lock.lock();
        try {
            boolean changed = isConnected ? connected.add(id) : connected.remove(id);
            if (changed) {
                version++;
            }
        } finally {
            lock.unlock();
        }
    }

    public Set<PlayerId> connected() {
        lock.lock();
        try {
            return Set.copyOf(connected);
        } finally {
            lock.unlock();
        }
    }

    public boolean isRemoved(PlayerId id) {
        lock.lock();
        try {
            return game != null && game.player(id) != null && game.player(id).status() == PlayerStatus.REMOVED;
        } finally {
            lock.unlock();
        }
    }

    /** The last notices, newest first. The caller holds the lock (see {@link ViewBuilder}). */
    List<String> recentNotices() {
        return List.copyOf(notices.reversed());
    }

    private Update record(Outcome outcome, boolean changed, Instant now) {
        List<Event> events = outcome.events();
        List<String> texts = Notices.texts(events, factory.board(), id -> game.player(id).nickname());
        texts.forEach(t -> {
            notices.addLast(t);
            if (notices.size() > RECENT_NOTICES) {
                notices.removeFirst();
            }
        });
        Set<PlayerId> removed = new HashSet<>();
        for (Event e : events) {
            if (e instanceof Event.PlayerRemoved r) {
                removed.add(r.player());
            }
        }
        if (changed) {
            touch(now);
        }
        return new Update(version, events, texts, removed, changed);
    }

    private void requireHost(String hostToken) {
        boolean isHost = seatByToken(hostToken).map(s -> s.id().equals(host)).orElse(false);
        if (!isHost) {
            throw new JoinException("Only the host can do that.");
        }
    }

    private void touch(Instant now) {
        version++;
        lastActivity = now;
    }
}
