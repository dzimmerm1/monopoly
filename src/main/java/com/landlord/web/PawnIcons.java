package com.landlord.web;

import com.landlord.rules.Pawn;

/** Display names and the inline-SVG label for each pawn (symbols live in img/pawns.svg). */
final class PawnIcons {

    private PawnIcons() {
    }

    static String name(Pawn pawn) {
        return switch (pawn) {
            case DUCK -> "Duck";
            case CAR -> "Car";
            case TOP_HAT -> "Top hat";
            case BATTLESHIP -> "Battleship";
            case DOG -> "Dog";
            case WHEELBARROW -> "Wheelbarrow";
            case PENGUIN -> "Penguin";
        };
    }

    /** Trusted markup: icon plus name. */
    static String label(Pawn pawn) {
        return icon(pawn) + "<span class=\"ll-pawn-name\">" + name(pawn) + "</span>";
    }

    static String icon(Pawn pawn) {
        return "<svg class=\"ll-pawn\" width=\"24\" height=\"24\" viewBox=\"0 0 32 32\" aria-hidden=\"true\">"
                + "<use href=\"/img/pawns.svg#pawn-" + pawn.name() + "\"/></svg>";
    }
}
