package com.landlord.rules;

import java.util.List;

/** The 40-space board. */
public record Board(List<Space> spaces) {

    public static final int SIZE = 40;
    public static final int JAIL = 10;
    public static final int GO_TO_JAIL = 30;

    public Board {
        spaces = List.copyOf(spaces);
    }

    public Space space(int index) {
        return spaces.get(index);
    }

    public List<Space> group(ColorGroup group) {
        return spaces.stream().filter(s -> s.group() == group).toList();
    }

    public int jailIndex() {
        return JAIL;
    }

    /** The next space of the given type going forward from {@code from}, wrapping around. */
    public int nextOfType(int from, SpaceType type) {
        for (int step = 1; step <= SIZE; step++) {
            int i = (from + step) % SIZE;
            if (spaces.get(i).type() == type) {
                return i;
            }
        }
        throw new IllegalArgumentException("no space of type " + type);
    }

    public int indexOf(String name) {
        return spaces.stream().filter(s -> s.name().equals(name)).mapToInt(Space::index).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown space " + name));
    }
}
