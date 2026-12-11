package com.landlord.session;

import com.landlord.rules.Dice;
import com.landlord.rules.IdentityShuffler;
import com.landlord.rules.ScriptedDice;
import com.landlord.rules.Shuffler;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Random;
import java.util.random.RandomGenerator;

/** Builds sessions and registries with scripted dice, identity shuffles and a seeded random. */
final class SessionFixture {

    static final Instant T0 = Instant.parse("2026-01-01T12:00:00Z");

    final ScriptedDice dice = new ScriptedDice();
    final GameFactory factory = new TestFactory(dice);

    GameSession session(String code) {
        return new GameSession(code, factory, new SeatTokens(new SecureRandom()), T0);
    }

    GameRegistry registry(InstantSource clock) {
        return new GameRegistry(factory, clock);
    }

    private static final class TestFactory extends GameFactory {
        private final ScriptedDice dice;
        private final Random random = new Random(42);

        TestFactory(ScriptedDice dice) {
            this.dice = dice;
        }

        @Override
        public Dice dice() {
            return dice;
        }

        @Override
        public Shuffler shuffler() {
            return new IdentityShuffler();
        }

        @Override
        public RandomGenerator random() {
            return random;
        }
    }
}
