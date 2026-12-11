package com.landlord.rules;

import java.time.Instant;

/** Public wrappers over Game's package-private test hooks, for session, live and web tests. */
public final class RulesTestAccess {

    private RulesTestAccess() {
    }

    public static void setCash(Game game, PlayerId id, int cash) {
        game.testSetCash(id, cash);
    }

    public static void setPosition(Game game, PlayerId id, int position) {
        game.testSetPosition(id, position);
    }

    public static void giveDeed(Game game, int space, PlayerId owner, int buildings, boolean mortgaged) {
        game.testGiveDeed(space, owner, buildings, mortgaged);
    }

    public static void openDebt(Game game, PlayerId debtor, PlayerId creditor, int amount, Instant now) {
        game.testOpenDebt(debtor, creditor, amount, now);
    }
}
