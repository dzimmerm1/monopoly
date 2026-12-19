package com.landlord.rules;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * What one player may do right now, for enabling buttons and highlighting properties. Built from the
 * same checks {@link Game#apply} uses. Never reveals another player's cash.
 */
public record LegalActions(
        boolean canRoll, Optional<Instant> rollAllowedAt, boolean rollIsRollAgain,
        boolean canEndTurn, boolean canBuy, boolean buyAffordable, boolean canPass,
        boolean canCallRent, boolean canPayDebt, boolean canTrade,
        Set<PlayerId> tradePartners, Set<Integer> tradeableSpaces, boolean canAnswerTrade, boolean canAcceptTrade,
        Set<Integer> buildable, Set<Integer> sellable, Set<Integer> mortgageable, Set<Integer> payOffable,
        boolean canPayJailFine, boolean canUseJailCard,
        Set<Integer> pendingMortgageDecisions,
        boolean isHost, boolean canSkipTurn, Set<PlayerId> removable, boolean canEndGame,
        boolean canPause, boolean canResume,
        Instant turnDeadline, Optional<Instant> debtDeadline) {

    public LegalActions {
        tradePartners = Set.copyOf(tradePartners);
        tradeableSpaces = Set.copyOf(tradeableSpaces);
        buildable = Set.copyOf(buildable);
        sellable = Set.copyOf(sellable);
        mortgageable = Set.copyOf(mortgageable);
        payOffable = Set.copyOf(payOffable);
        pendingMortgageDecisions = Set.copyOf(pendingMortgageDecisions);
        removable = Set.copyOf(removable);
    }

    /** Nothing to do: a spectator, or the game is over. */
    public static LegalActions none(Instant turnDeadline) {
        return new LegalActions(false, Optional.empty(), false, false, false, false, false, false, false, false,
                Set.of(), Set.of(), false, false, Set.of(), Set.of(), Set.of(), Set.of(), false, false, Set.of(),
                false, false, Set.of(), false, false, false, turnDeadline, Optional.empty());
    }
}
