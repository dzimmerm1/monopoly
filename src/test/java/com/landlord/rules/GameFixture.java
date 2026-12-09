package com.landlord.rules;

import com.landlord.board.BoardLoader;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Builds games for tests: players p1…pN (p1 hosts), real board and decks, scripted dice. */
final class GameFixture {

    static final Instant T0 = Instant.parse("2026-01-01T12:00:00Z");
    static final Board BOARD = BoardLoader.loadBoard("boards/lancaster.json");
    static final Map<DeckType, List<Card>> DECKS = BoardLoader.loadCards("boards/lancaster-cards.json", BOARD);

    final Game game;
    final ScriptedDice dice;

    private GameFixture(Game game, ScriptedDice dice) {
        this.game = game;
        this.dice = dice;
    }

    static GameFixture of(int players, int... dice) {
        ScriptedDice scripted = new ScriptedDice(dice);
        List<Game.NewPlayer> list = new ArrayList<>();
        for (int i = 1; i <= players; i++) {
            list.add(new Game.NewPlayer(p(i), "P" + i, Pawn.values()[i - 1]));
        }
        Game game = Game.start(BOARD, DECKS, list, p(1), scripted, new IdentityShuffler(), T0);
        return new GameFixture(game, scripted);
    }

    static Game game(int players, int... dice) {
        return of(players, dice).game;
    }

    static PlayerId p(int n) {
        return new PlayerId("p" + n);
    }

    static Instant at(long seconds) {
        return T0.plus(Duration.ofSeconds(seconds));
    }
}
