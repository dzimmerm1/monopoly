package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Trades, debts and mortgage decisions overlapping (final review findings). */
class OverlapTest {

    private static final Terms GAP_FOR_10 = new Terms(Set.of(1), Set.of(), 0, 10, List.of(), List.of());

    /** p1 lands on p3's Strasburg, proposes a trade to p2, and p3 calls rent while the trade is open. */
    private Game rentCalledDuringTrade() {
        Game g = GameFixture.game(3, 4, 5, 1, 2);
        g.testGiveDeed(9, p(3), 0, false);
        g.testGiveDeed(1, p(1), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(1), new Command.ProposeTrade(p(2), GAP_FOR_10), at(1));
        g.apply(p(3), new Command.CallRent(), at(2));
        return g;
    }

    @Test
    void declinedTradeLeavesRentDebtBlockingEndTurn() {
        Game g = rentCalledDuringTrade();
        g.apply(p(2), new Command.DeclineTrade(), at(3));
        assertThat(g.phase()).isEqualTo(Phase.DEBT_DUE);
        assertThatThrownBy(() -> g.apply(p(1), new Command.EndTurn(), at(4))).isInstanceOf(RejectedException.class);
        g.apply(p(1), new Command.PayDebt(), at(5));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        g.apply(p(1), new Command.EndTurn(), at(6));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThatThrownBy(() -> g.apply(p(2), new Command.EndTurn(), at(7))).isInstanceOf(RejectedException.class);
    }

    @Test
    void debtPaidDuringTradeThenTradeClosesToTurnPhase() {
        Game g = rentCalledDuringTrade();
        g.apply(p(1), new Command.PayDebt(), at(3));
        assertThat(g.phase()).isEqualTo(Phase.TRADE_OPEN);
        g.apply(p(2), new Command.DeclineTrade(), at(4));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        g.apply(p(1), new Command.EndTurn(), at(5));
        assertThat(g.current().id()).isEqualTo(p(2));
    }

    @Test
    void rollAgainBlockedWhileOwing() {
        Game g = GameFixture.game(3, 2, 2);                    // 0 -> 4 County Tax (paid), doubles pending
        g.testGiveDeed(1, p(1), 0, false);
        g.testOpenDebt(p(1), p(3), 10, T0);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Roll(), T0)).isInstanceOf(RejectedException.class);
    }

    @Test
    void queuedFeeDebtAndDecisionUnwindToTurnPhase() {
        Game g = GameFixture.game(2, 4, 5);
        g.testGiveDeed(9, p(2), 0, false);
        g.testGiveDeed(37, p(1), 0, true);                     // fee 17
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(2), new Command.CallRent(), at(1));
        g.apply(p(1), new Command.ProposeTrade(p(2), new Terms(Set.of(37), Set.of(), 0, 0, List.of(), List.of())), at(2));
        g.apply(p(2), new Command.AcceptTrade(), at(3));
        g.apply(p(1), new Command.PayDebt(), at(4));            // rent paid; p2's fee debt opens
        assertThat(g.debt().orElseThrow().debtor()).isEqualTo(p(2));
        g.apply(p(2), new Command.PayDebt(), at(5));
        assertThat(g.phase()).isEqualTo(Phase.MORTGAGE_DECISION);
        g.apply(p(2), new Command.DecideTransferredMortgage(37, false), at(6));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        g.apply(p(1), new Command.EndTurn(), at(7));
        assertThat(g.current().id()).isEqualTo(p(2));
    }

    @Test
    void rentIsPricedWhenThePawnLands() {
        Game g = GameFixture.game(2, 4, 5);
        g.testGiveDeed(6, p(2), 0, false);
        g.testGiveDeed(8, p(2), 0, false);
        g.testGiveDeed(9, p(2), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(1), new Command.EndTurn(), at(1));
        g.apply(p(2), new Command.Build(Map.of(6, 4, 8, 4, 9, 4)), at(6));
        g.apply(p(2), new Command.CallRent(), at(7));
        assertThat(g.debt().orElseThrow().amount()).isEqualTo(16);
    }

    @Test
    void hostMaySkipDuringARentPayment() {
        Game g = GameFixture.game(3, 1, 2, 4, 5);
        g.testGiveDeed(9, p(3), 0, false);
        g.apply(p(1), new Command.Roll(), T0);                 // p1 -> 3, unowned
        g.apply(p(1), new Command.Pass(), at(1));
        g.apply(p(1), new Command.EndTurn(), at(2));
        g.apply(p(2), new Command.Roll(), at(3));              // p2 -> 9, p3's
        g.apply(p(3), new Command.CallRent(), at(4));
        Outcome out = g.apply(p(1), new Command.SkipTurn(), at(5));
        assertThat(out.events()).contains(new Event.TurnSkipped(p(2)));
        assertThat(g.current().id()).isEqualTo(p(3));
        assertThat(g.phase()).isEqualTo(Phase.DEBT_DUE);
        g.apply(p(2), new Command.PayDebt(), at(6));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
    }

    @Test
    void hostMaySkipDuringATrade() {
        Game g = GameFixture.game(3, 1, 2);
        g.testGiveDeed(1, p(2), 0, false);
        g.testSetCurrent(p(2));
        g.apply(p(2), new Command.ProposeTrade(p(3), GAP_FOR_10), T0);
        g.apply(p(1), new Command.SkipTurn(), at(1));
        assertThat(g.trade()).isEmpty();
        assertThat(g.current().id()).isEqualTo(p(3));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
    }
}
