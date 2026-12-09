package com.landlord.rules;

import java.util.List;

/** Shuffles the decks at the start of a game. */
public interface Shuffler {
    <T> List<T> shuffle(List<T> items);
}
