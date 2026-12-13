package com.landlord.rules;

import java.util.List;

/** Keeps the original order, so decks come out in JSON order. */
public final class IdentityShuffler implements Shuffler {
    @Override
    public <T> List<T> shuffle(List<T> items) {
        return List.copyOf(items);
    }
}
