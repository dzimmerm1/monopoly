package com.landlord.rules;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The even-building and even-selling rules (spec §5.6, §6.4) as pure functions over the deeds. */
public final class Buildings {

    private Buildings() {
    }

    /** The owner holds every street in the group and none of them is mortgaged. */
    public static boolean groupBuildable(Board board, Map<Integer, Deed> deeds, ColorGroup group, PlayerId owner) {
        return RentCalculator.ownsWholeGroupUnmortgaged(board, deeds, group, owner);
    }

    /** One more building may go on {@code space}: it's a street at the lowest level in a buildable group. */
    public static boolean canAddOne(Board board, Map<Integer, Deed> deeds, int space, PlayerId owner) {
        Space s = board.space(space);
        Deed d = deeds.get(space);
        if (s.type() != SpaceType.STREET || d == null || !d.owner().equals(owner) || d.buildings() >= Rules.HOTEL) {
            return false;
        }
        return groupBuildable(board, deeds, s.group(), owner) && d.buildings() == minLevel(board, deeds, s.group());
    }

    /** A building may be sold from {@code space}: it has one, and it is at the highest level in its group. */
    public static boolean canRemoveOne(Board board, Map<Integer, Deed> deeds, int space, PlayerId owner) {
        Space s = board.space(space);
        Deed d = deeds.get(space);
        if (s.type() != SpaceType.STREET || d == null || !d.owner().equals(owner) || d.buildings() == 0) {
            return false;
        }
        return d.buildings() == maxLevel(board, deeds, s.group());
    }

    public static Set<Integer> sellableSpaces(Board board, Map<Integer, Deed> deeds, PlayerId owner) {
        Set<Integer> result = new TreeSet<>();
        for (Integer space : deeds.keySet()) {
            if (canRemoveOne(board, deeds, space, owner)) {
                result.add(space);
            }
        }
        return result;
    }

    public static boolean groupHasBuildings(Board board, Map<Integer, Deed> deeds, ColorGroup group) {
        if (group == null) {
            return false;
        }
        return maxLevel(board, deeds, group) > 0;
    }

    static int minLevel(Board board, Map<Integer, Deed> deeds, ColorGroup group) {
        int min = Integer.MAX_VALUE;
        for (Space s : board.group(group)) {
            Deed d = deeds.get(s.index());
            min = Math.min(min, d == null ? 0 : d.buildings());
        }
        return min;
    }

    static int maxLevel(Board board, Map<Integer, Deed> deeds, ColorGroup group) {
        int max = 0;
        for (Space s : board.group(group)) {
            Deed d = deeds.get(s.index());
            max = Math.max(max, d == null ? 0 : d.buildings());
        }
        return max;
    }
}
