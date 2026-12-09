package com.landlord.rules;

import java.util.Map;

/** Rent amounts (spec §6.3). */
public final class RentCalculator {

    private RentCalculator() {
    }

    /** The rent due for landing on {@code space}; 0 if unowned or mortgaged. */
    public static int rent(Board board, Map<Integer, Deed> deeds, int space, int diceTotal) {
        Deed deed = deeds.get(space);
        if (deed == null || deed.mortgaged()) {
            return 0;
        }
        Space s = board.space(space);
        return switch (s.type()) {
            case STREET -> streetRent(board, deeds, s, deed);
            case ROUTE -> s.rents().get(countOwned(board, deeds, deed.owner(), SpaceType.ROUTE) - 1);
            case UTILITY -> diceTotal * (countOwned(board, deeds, deed.owner(), SpaceType.UTILITY) == 2 ? 10 : 4);
            default -> 0;
        };
    }

    private static int streetRent(Board board, Map<Integer, Deed> deeds, Space s, Deed deed) {
        if (deed.buildings() > 0) {
            return s.rents().get(deed.buildings());
        }
        int base = s.rents().get(0);
        return ownsWholeGroupUnmortgaged(board, deeds, s.group(), deed.owner()) ? base * 2 : base;
    }

    static boolean ownsWholeGroupUnmortgaged(Board board, Map<Integer, Deed> deeds, ColorGroup group, PlayerId owner) {
        for (Space member : board.group(group)) {
            Deed d = deeds.get(member.index());
            if (d == null || !d.owner().equals(owner) || d.mortgaged()) {
                return false;
            }
        }
        return true;
    }

    private static int countOwned(Board board, Map<Integer, Deed> deeds, PlayerId owner, SpaceType type) {
        int n = 0;
        for (Map.Entry<Integer, Deed> e : deeds.entrySet()) {
            if (e.getValue().owner().equals(owner) && board.space(e.getKey()).type() == type) {
                n++;
            }
        }
        return n;
    }
}
