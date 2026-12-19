package com.landlord.rules;

import org.junit.jupiter.api.Test;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallRentTest {

    /** p2 owns Strasburg (9); p1 rolls 4+5 from Start and lands on it at T0. */
    private Game landOnP2Strasburg(int players, int... moreDice) {
        int[] dice = new int[2 + moreDice.length];
        dice[0] = 4;
        dice[1] = 5;
        System.arraycopy(moreDice, 0, dice, 2, moreDice.length);
        Game g = GameFixture.game(players, dice);
        g.testGiveDeed(9, p(2), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        return g;
    }

    @Test
    void windowOpensWithCountdown() {
        Game g = landOnP2Strasburg(2);
        assertThat(g.rentWindow()).hasValue(new RentWindow(p(2), p(1), 9, 9, 8));
        assertThat(g.rollAllowedAt()).hasValue(T0.plusSeconds(10)); // 5 s animation allowance + 5 s
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
    }

    /** Final review 1: the owner's 5 seconds start after the dice and walk animation allowance. */
    @Test
    void countdownLeavesFiveSecondsAfterAnimation() {
        Game g = landOnP2Strasburg(2);
        assertThat(g.rollAllowedAt().orElseThrow())
                .isAfterOrEqualTo(T0.plusSeconds(Rules.ANIMATION_ALLOWANCE_SECONDS + Rules.ROLL_COUNTDOWN_SECONDS));
    }

    /** Final review 1: a card move onto an owned property gets the same allowance. */
    @Test
    void cardMoveCountdownLeavesFiveSecondsAfterAnimation() {
        GameFixture f = GameFixture.of(2, 3, 4);                     // 0 -> 7 Market Day
        f.game.testPutCardOnTop(DeckType.MARKET_DAY, 6);              // nearest route -> 15
        f.game.testGiveDeed(15, p(2), 0, false);
        f.game.apply(p(1), new Command.Roll(), T0);
        assertThat(f.game.rentWindow()).isPresent();
        assertThat(f.game.rollAllowedAt().orElseThrow())
                .isAfterOrEqualTo(T0.plusSeconds(Rules.ANIMATION_ALLOWANCE_SECONDS + Rules.ROLL_COUNTDOWN_SECONDS));
    }

    @Test
    void rollBlockedDuringCountdown() {
        Game g = landOnP2Strasburg(2, 1, 2);
        g.apply(p(1), new Command.EndTurn(), at(1));
        assertThatThrownBy(() -> g.apply(p(2), new Command.Roll(), at(9)))
                .isInstanceOf(RejectedException.class).hasMessageContaining("countdown");
        g.apply(p(2), new Command.Roll(), at(10));
        assertThat(g.player(p(2)).position()).isEqualTo(3);
    }

    @Test
    void uncalledRentIsLostOnNextRoll() {
        Game g = landOnP2Strasburg(2, 1, 2);
        g.apply(p(1), new Command.EndTurn(), at(1));
        g.apply(p(2), new Command.Roll(), at(11));
        assertThat(g.rentWindow()).isEmpty();
        assertThat(g.player(p(1)).cash()).isEqualTo(1500);
        assertThatThrownBy(() -> g.apply(p(2), new Command.CallRent(), at(12))).isInstanceOf(RejectedException.class);
    }

    @Test
    void calledRentCreatesDebt() {
        Game g = landOnP2Strasburg(2);
        Outcome called = g.apply(p(2), new Command.CallRent(), at(2));
        assertThat(called.events()).contains(new Event.RentCalled(p(2), p(1), 9, 8));
        assertThat(g.debt()).hasValueSatisfying(d -> {
            assertThat(d.debtor()).isEqualTo(p(1));
            assertThat(d.creditor()).isEqualTo(p(2));
            assertThat(d.amount()).isEqualTo(8);
            assertThat(d.deadline()).isEqualTo(at(32));
        });
        assertThat(g.phase()).isEqualTo(Phase.DEBT_DUE);
        assertThat(g.rentWindow()).isEmpty();

        Outcome paid = g.apply(p(1), new Command.PayDebt(), at(3));
        assertThat(paid.events()).contains(new Event.DebtPaid(p(1), p(2), 8, false, java.util.List.of()));
        assertThat(g.player(p(1)).cash()).isEqualTo(1492);
        assertThat(g.player(p(2)).cash()).isEqualTo(1508);
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        assertThat(g.debt()).isEmpty();
    }

    @Test
    void onlyOwnerMayCallRent() {
        Game g = landOnP2Strasburg(3);
        assertThatThrownBy(() -> g.apply(p(3), new Command.CallRent(), at(1))).isInstanceOf(RejectedException.class);
        assertThatThrownBy(() -> g.apply(p(1), new Command.CallRent(), at(1))).isInstanceOf(RejectedException.class);
    }

    @Test
    void noWindowOnMortgagedOrOwnProperty() {
        Game g = GameFixture.game(2, 4, 5);
        g.testGiveDeed(9, p(2), 0, true);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.rentWindow()).isEmpty();
        assertThat(g.rollAllowedAt()).isEmpty();

        Game own = GameFixture.game(2, 4, 5);
        own.testGiveDeed(9, p(1), 0, false);
        own.apply(p(1), new Command.Roll(), T0);
        assertThat(own.rentWindow()).isEmpty();
    }

    @Test
    void cannotPayWithoutCash() {
        Game g = landOnP2Strasburg(2);
        g.apply(p(2), new Command.CallRent(), at(1));
        g.testSetCash(p(1), 5);
        assertThatThrownBy(() -> g.apply(p(1), new Command.PayDebt(), at(2)))
                .isInstanceOf(RejectedException.class).hasMessageContaining("not enough cash");
    }

    /** Review Focus 1: the owner calls rent after the lander ended their turn, before the next roll. */
    @Test
    void rentCalledAfterLanderEndedTurn() {
        Game g = GameFixture.game(3, 4, 5, 1, 2);
        g.testGiveDeed(9, p(3), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(1), new Command.EndTurn(), at(1));        // now p2's turn
        g.apply(p(3), new Command.CallRent(), at(3));       // p3 calls before p2 rolls
        assertThat(g.debt().orElseThrow().debtor()).isEqualTo(p(1));
        assertThatThrownBy(() -> g.apply(p(2), new Command.Roll(), at(6)))
                .isInstanceOf(RejectedException.class);
        assertThatThrownBy(() -> g.apply(p(2), new Command.EndTurn(), at(6)))
                .isInstanceOf(RejectedException.class);
        // p1 may not trade while owing on someone else's turn (Task 11); mortgaging is covered in MortgageTest.
        assertThatThrownBy(() -> g.apply(p(1), new Command.ProposeTrade(p(3),
                new Terms(java.util.Set.of(), java.util.Set.of(9), 10, 0, java.util.List.of(), java.util.List.of())), at(6)))
                .isInstanceOf(RejectedException.class);
        g.apply(p(1), new Command.PayDebt(), at(7));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(g.current().id()).isEqualTo(p(2));
        g.apply(p(2), new Command.Roll(), at(10));
        assertThat(g.player(p(2)).position()).isEqualTo(3);
    }

    @Test
    void turnTimerPausedWhileDebtOpen() {
        Game g = landOnP2Strasburg(2);
        g.apply(p(2), new Command.CallRent(), at(2));
        g.apply(p(1), new Command.PayDebt(), at(20));
        assertThat(g.turnDeadline()).isEqualTo(at(80));
    }
}
