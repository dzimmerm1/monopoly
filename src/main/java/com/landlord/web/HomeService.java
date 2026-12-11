package com.landlord.web;

import com.landlord.rules.Pawn;
import com.landlord.session.GameRegistry;
import com.landlord.session.GameSession;
import com.landlord.session.JoinException;
import com.landlord.session.Seat;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.InstantSource;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** The start, join and seat-lookup rules of the pages, free of JSF so they can be tested alone. */
@ApplicationScoped
public class HomeService {

    static final int CODE_LENGTH = 5;
    static final String NO_SUCH_GAME = "No game with that code.";

    @Inject
    GameRegistry registry;

    @Inject
    InstantSource clock;

    public GameRegistry.Created startGame(String nickname, Pawn pawn) {
        return registry.create(nickname, pawn);
    }

    /** Joins the lobby of the game with this code. Refusals come out as {@link JoinException}. */
    public Seat join(String code, String nickname, Pawn pawn) {
        GameSession session = registry.find(code).orElseThrow(() -> new JoinException(NO_SUCH_GAME));
        return session.join(nickname, pawn, clock.instant());
    }

    /** The icons already taken in that game; none until the code is complete and names a game. */
    public Set<Pawn> takenPawns(String code) {
        if (code == null || code.trim().length() != CODE_LENGTH) {
            return Set.of();
        }
        return registry.find(code).map(GameSession::takenPawns).orElse(Set.of());
    }

    /** The seat this token holds in that game, unless it is unknown or the player was removed. */
    public Optional<Seat> seat(String code, String token) {
        if (code == null || token == null) {
            return Optional.empty();
        }
        return registry.seat(code, token);
    }

    /** True when this token held a seat in that game and the player was removed (spec §7.5). */
    public boolean removed(String code, String token) {
        if (code == null || token == null) {
            return false;
        }
        return registry.find(code)
                .flatMap(s -> s.seatByToken(token).map(seat -> s.isRemoved(seat.id())))
                .orElse(false);
    }

    public static String normalize(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }
}
