package com.landlord.rules;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public final class RandomShuffler implements Shuffler {

    private final Random random;

    public RandomShuffler() {
        this(new SecureRandom());
    }

    public RandomShuffler(Random random) {
        this.random = random;
    }

    @Override
    public <T> List<T> shuffle(List<T> items) {
        List<T> copy = new ArrayList<>(items);
        Collections.shuffle(copy, random);
        return copy;
    }
}
