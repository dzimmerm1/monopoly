package com.landlord.rules;

import java.util.ArrayDeque;
import java.util.Deque;

/** Dice that return a scripted sequence of values, then fail loudly. */
public final class ScriptedDice implements Dice {

    private final Deque<Integer> values = new ArrayDeque<>();

    public ScriptedDice(int... values) {
        add(values);
    }

    public void add(int... more) {
        for (int v : more) {
            values.add(v);
        }
    }

    @Override
    public int roll() {
        Integer v = values.poll();
        if (v == null) {
            throw new IllegalStateException("scripted dice exhausted");
        }
        return v;
    }
}
