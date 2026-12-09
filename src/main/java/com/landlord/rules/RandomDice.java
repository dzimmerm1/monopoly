package com.landlord.rules;

import java.security.SecureRandom;
import java.util.random.RandomGenerator;

/** Server-side dice (spec §5.2: the server chooses the values). */
public final class RandomDice implements Dice {

    private final RandomGenerator random;

    public RandomDice() {
        this(new SecureRandom());
    }

    public RandomDice(RandomGenerator random) {
        this.random = random;
    }

    @Override
    public int roll() {
        return random.nextInt(1, 7);
    }
}
