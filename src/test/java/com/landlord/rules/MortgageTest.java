package com.landlord.rules;

import org.junit.jupiter.api.Test;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MortgageTest {

    @Test
    void mortgagePaysHalf() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, false);
        Outcome out = g.apply(p(1), new Command.Mortgage(9), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1560);
        assertThat(g.deed(9).orElseThrow().mortgaged()).isTrue();
        assertThat(out.events()).containsExactly(new Event.Mortgaged(p(1), 9, 60));
    }

    @Test
    void cannotMortgageWithBuildingsInGroup() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(6, p(1), 1, false);
        g.testGiveDeed(8, p(1), 1, false);
        g.testGiveDeed(9, p(1), 0, false);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Mortgage(9), T0))
                .isInstanceOf(RejectedException.class).hasMessageContaining("sell");
    }

    @Test
    void cannotMortgageSomeoneElses() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(2), 0, false);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Mortgage(9), T0)).isInstanceOf(RejectedException.class);
    }

    @Test
    void payOffCostsPlusTenPercent() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, true);
        Outcome out = g.apply(p(1), new Command.PayOffMortgage(9), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500 - 66);
        assertThat(g.deed(9).orElseThrow().mortgaged()).isFalse();
        assertThat(out.events()).containsExactly(new Event.MortgagePaidOff(p(1), 9, 66));
    }

    @Test
    void payOffRoundsInterestUp() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(11, p(1), 0, true);  // Bird-in-Hand 130, mortgage 65, +10% = 71.5 -> 72
        g.apply(p(1), new Command.PayOffMortgage(11), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500 - 72);
    }

    @Test
    void transferredMortgageChargesFee() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, true);
        g.transferDeedForTest(9, p(2), T0);
        assertThat(g.deed(9).orElseThrow().owner()).isEqualTo(p(2));
        assertThat(g.player(p(2)).cash()).isEqualTo(1494);
        assertThat(g.phase()).isEqualTo(Phase.MORTGAGE_DECISION);
        assertThat(g.pendingMortgageDecisions(p(2))).containsExactly(9);
    }

    @Test
    void payOffNowAtPar() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, true);
        g.transferDeedForTest(9, p(2), T0);
        g.apply(p(2), new Command.DecideTransferredMortgage(9, true), at(1));
        assertThat(g.player(p(2)).cash()).isEqualTo(1494 - 60);
        assertThat(g.deed(9).orElseThrow().mortgaged()).isFalse();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
    }

    @Test
    void keepThenLaterCostsPlusTen() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, true);
        g.transferDeedForTest(9, p(2), T0);
        g.apply(p(2), new Command.DecideTransferredMortgage(9, false), at(1));
        assertThat(g.deed(9).orElseThrow().payOffAtPar()).isFalse();
        // p2 pays off on their own turn
        g.testSetCurrent(p(2));
        g.apply(p(2), new Command.PayOffMortgage(9), at(2));
        assertThat(g.player(p(2)).cash()).isEqualTo(1494 - 66);
    }

    @Test
    void decisionTimesOutToKeep() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, true);
        g.transferDeedForTest(9, p(2), T0);
        g.tick(at(29));
        assertThat(g.deed(9).orElseThrow().payOffAtPar()).isTrue();
        g.tick(at(31));
        assertThat(g.deed(9).orElseThrow().payOffAtPar()).isFalse();
        assertThat(g.pendingMortgageDecisions(p(2))).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
    }

    /** Task 7 follow-up: a debtor may mortgage while it isn't their turn. */
    @Test
    void debtorMayMortgageOffTurn() {
        Game g = GameFixture.game(3, 4, 5, 1, 2);
        g.testGiveDeed(9, p(3), 0, false);
        g.testGiveDeed(1, p(1), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(1), new Command.EndTurn(), at(1));
        g.apply(p(3), new Command.CallRent(), at(2));
        g.apply(p(1), new Command.Mortgage(1), at(3));
        assertThat(g.deed(1).orElseThrow().mortgaged()).isTrue();
        assertThatThrownBy(() -> g.apply(p(2), new Command.Mortgage(1), at(3))).isInstanceOf(RejectedException.class);
    }
}
