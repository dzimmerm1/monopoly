package com.landlord.rules;

/** A player's intent (spec §9.2). The engine decides whether it is legal. */
public sealed interface Command {

    record Roll() implements Command { }

    /** Current player only: opening Trade, Mortgage or Build, or tapping a property. No effect, but it counts as a move (spec §5.7). */
    record Touch() implements Command { }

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

    record Mortgage(int space) implements Command { }

    record PayOffMortgage(int space) implements Command { }

    /** After receiving a mortgaged property: pay it off now at par, or keep it mortgaged (spec §6.5). */
    record DecideTransferredMortgage(int space, boolean payOffNow) implements Command { }

    record PayJailFine() implements Command { }

    record UseJailCard() implements Command { }

    /** Terms are from the proposer's (trader's) side. */
    record ProposeTrade(PlayerId partner, Terms terms) implements Command { }

    record AcceptTrade() implements Command { }

    record DeclineTrade() implements Command { }

    /** New terms, still written from the original trader's side. */
    record CounterTrade(Terms terms) implements Command { }

    /** Host only: pass the current player's turn without counting a forfeit. */
    record SkipTurn() implements Command { }

    /** Host only, never the host themselves. */
    record RemovePlayer(PlayerId player) implements Command { }

    /** Host only: end now and rank everyone by liquidation value. */
    record EndGameEarly() implements Command { }

    /** Host only: stop every timer. While paused only ResumeGame and EndGameEarly are accepted. */
    record PauseGame() implements Command { }

    /** Host only: every timer carries on from where it stopped. */
    record ResumeGame() implements Command { }
}
