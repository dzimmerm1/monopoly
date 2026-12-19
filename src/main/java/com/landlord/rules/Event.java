package com.landlord.rules;

/** Something that happened. Events never carry a balance (spec §4.4), except GameOver. */
public sealed interface Event {

    record TurnStarted(PlayerId player) implements Event { }

    record DiceRolled(PlayerId player, int d1, int d2) implements Event { }

    record Moved(PlayerId player, int from, int to, boolean passedStart) implements Event { }

    record WentToJail(PlayerId player) implements Event { }

    record TurnEnded(PlayerId player) implements Event { }

    record Bought(PlayerId player, int space, int price) implements Event { }

    record Passed(PlayerId player, int space) implements Event { }

    record Built(PlayerId player, ColorGroup group, int houses, int hotels, int cost) implements Event { }

    record BuildingsSold(PlayerId player, ColorGroup group, int houses, int hotels, int refund) implements Event { }

    record Mortgaged(PlayerId player, int space, int amount) implements Event { }

    record MortgagePaidOff(PlayerId player, int space, int cost) implements Event { }

    record MortgageTransferFee(PlayerId player, int space, int fee) implements Event { }

    record CardDrawn(PlayerId player, DeckType deck, int number, String text) implements Event { }

    record TaxPaid(PlayerId player, int amount) implements Event { }

    record LeftJail(PlayerId player, String how) implements Event { }

    record JailCardUsed(PlayerId player, DeckType deck) implements Event { }

    record TradeOpened(PlayerId trader, PlayerId partner) implements Event { }

    record TradeCountered(PlayerId by) implements Event { }

    record TradeDeclined(PlayerId by, boolean timedOut) implements Event { }

    /** An open offer was withdrawn because the side offering it can no longer pay what it offered. Names no cause. */
    record TradeCancelled(PlayerId trader, PlayerId partner) implements Event { }

    /** The final deal is public, cash included (spec §5.4). */
    record TradeCompleted(PlayerId trader, PlayerId partner, Terms terms) implements Event { }

    record TurnForfeited(PlayerId player) implements Event { }

    record TurnSkipped(PlayerId player) implements Event { }

    record PlayerRemoved(PlayerId player) implements Event { }

    record HostChanged(PlayerId host) implements Event { }

    record GamePaused(PlayerId host) implements Event { }

    record GameResumed(PlayerId host) implements Event { }

    /** {@code creditor} is null when the debt was owed to the bank. */
    record Bankrupt(PlayerId debtor, PlayerId creditor) implements Event { }

    /** The only event that carries money totals (spec §7.1). Highest first; the winner leads. */
    record GameOver(java.util.List<Result> results) implements Event {
        public GameOver {
            results = java.util.List.copyOf(results);
        }
    }

    record RentCalled(PlayerId owner, PlayerId lander, int space, int amount) implements Event { }

    /** {@code creditor} is null for the bank. {@code raisedBy} lists what was sold or mortgaged automatically. */
    record DebtPaid(PlayerId debtor, PlayerId creditor, int amount, boolean automatic,
                    java.util.List<String> raisedBy) implements Event {
        public DebtPaid {
            raisedBy = java.util.List.copyOf(raisedBy);
        }
    }
}
