package com.landlord.live;

import com.landlord.rules.Dice;
import com.landlord.rules.IdentityShuffler;
import com.landlord.rules.ScriptedDice;
import com.landlord.rules.Shuffler;
import com.landlord.session.GameFactory;
import io.quarkus.test.Mock;
import jakarta.enterprise.context.ApplicationScoped;

import java.security.SecureRandom;
import java.util.random.RandomGenerator;

/**
 * Scripted dice, decks in file order, and seats that keep their lobby order when the game starts, so the
 * host (p1) moves first. Invite codes stay random.
 */
@Mock
@ApplicationScoped
public class TestGameFactory extends GameFactory {

    private volatile ScriptedDice dice = new ScriptedDice();

    /** Fresh dice for the next game; call before each test. */
    public void reset() {
        dice = new ScriptedDice();
    }

    public void push(int... values) {
        dice.add(values);
    }

    @Override
    public Dice dice() {
        ScriptedDice forThisGame = dice;
        return forThisGame::roll;
    }

    @Override
    public Shuffler shuffler() {
        return new IdentityShuffler();
    }

    @Override
    public RandomGenerator random() {
        return KEEP_SEAT_ORDER;
    }

    /**
     * {@code Collections.shuffle} swaps element {@code i-1} with {@code nextInt(i)}; answering {@code i-1}
     * leaves the order alone. Seat counts are at most 6, invite codes ask for bounds of 31.
     */
    private static final RandomGenerator KEEP_SEAT_ORDER = new RandomGenerator() {
        private final SecureRandom secure = new SecureRandom();

        @Override
        public long nextLong() {
            return secure.nextLong();
        }

        @Override
        public int nextInt(int bound) {
            return bound <= 6 ? bound - 1 : secure.nextInt(bound);
        }
    };
}
