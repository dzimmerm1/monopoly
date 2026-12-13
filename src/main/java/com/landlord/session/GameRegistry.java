package com.landlord.session;

import com.landlord.rules.Pawn;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** All live sessions, by invite code. */
@ApplicationScoped
public class GameRegistry {

    static final Duration IDLE_LIMIT = Duration.ofHours(6);

    @Inject
    GameFactory factory;

    @Inject
    InstantSource clock;

    private final Map<String, GameSession> sessions = new ConcurrentHashMap<>();
    private final SeatTokens tokens = new SeatTokens(new SecureRandom());
    private InviteCodes codes;

    public GameRegistry() {
    }

    /** For plain unit tests. */
    GameRegistry(GameFactory factory, InstantSource clock) {
        this.factory = factory;
        this.clock = clock;
        init();
    }

    @PostConstruct
    void init() {
        codes = new InviteCodes(factory.random());
    }

    /** A new session and the seat of its host. */
    public record Created(GameSession session, Seat host) {
    }

    public Created create(String nickname, Pawn pawn) {
        Instant now = clock.instant();
        while (true) {
            GameSession session = new GameSession(codes.next(), factory, tokens, now);
            if (sessions.putIfAbsent(session.code(), session) == null) {
                Seat host;
                try {
                    host = session.join(nickname, pawn, now);
                } catch (RuntimeException e) {
                    sessions.remove(session.code());
                    throw e;
                }
                return new Created(session, host);
            }
        }
    }

    public Optional<GameSession> find(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(sessions.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    /** The seat for a token, unless that player has been removed from the game. */
    public Optional<Seat> seat(String code, String token) {
        return find(code).flatMap(s -> s.seatByToken(token).filter(seat -> !s.isRemoved(seat.id())));
    }

    /** For tests that build a session themselves. */
    void register(GameSession session) {
        sessions.put(session.code(), session);
    }

    public Collection<GameSession> all() {
        return sessions.values();
    }

    public void removeIdle(Instant now) {
        sessions.values().removeIf(s -> Duration.between(s.lastActivity(), now).compareTo(IDLE_LIMIT) >= 0);
    }
}
