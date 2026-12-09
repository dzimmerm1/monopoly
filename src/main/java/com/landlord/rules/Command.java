package com.landlord.rules;

/** A player's intent (spec §9.2). The engine decides whether it is legal. */
public sealed interface Command {

    record Roll() implements Command { }

    record EndTurn() implements Command { }

    record Buy() implements Command { }

    record Pass() implements Command { }

    record CallRent() implements Command { }

    record PayDebt() implements Command { }

    /** Houses to add per space, applied one at a time under the even rule. A 5th step on a street is a hotel. */
    record Build(java.util.Map<Integer, Integer> housesBySpace) implements Command {
        public Build {
            housesBySpace = java.util.Map.copyOf(housesBySpace);
        }
    }

    record SellBuilding(int space) implements Command { }

    record SellGroup(ColorGroup group) implements Command { }
}
