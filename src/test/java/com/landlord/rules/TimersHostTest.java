package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TimersHostTest {

    @Test
    void touchDoesNotExtendDebtDeadline() {
        Game g = GameFixture.game(2);
        g.testOpenDebt(p(1), p(2), 100, T0);                   // p1 is current and owes; due at +30
        Instant due = g.debt().orElseThrow().deadline();
        g.apply(p(1), new Command.Touch(), at(20));
        assertThat(g.debt().orElseThrow().deadline()).isEqualTo(due);
    }

    @Test
    void touchRestartsTimerAndResetsForfeits() {
        Game g = GameFixture.game(2);
        g.tick(at(61));                                        // p1 forfeits
        g.tick(at(122));                                       // p2 forfeits; p1's turn starts, due at +182
        assertThat(g.player(p(1)).consecutiveForfeits()).isEqualTo(1);
        assertThat(g.turnDeadline()).isEqualTo(at(182));
        assertThatThrownBy(() -> g.apply(p(2), new Command.Touch(), at(130)))
                .isInstanceOf(RejectedException.class);
        Outcome out = g.apply(p(1), new Command.Touch(), at(160));
        assertThat(out.events()).isEmpty();
        assertThat(g.turnDeadline()).isEqualTo(at(220));
        assertThat(g.player(p(1)).consecutiveForfeits()).isZero();
    }

    @Test
    void idle60sForfeitsTurn() {
        Game g = GameFixture.game(3);
        assertThat(g.tick(at(60)).events()).isEmpty();
        Outcome out = g.tick(at(61));
        assertThat(out.events()).contains(new Event.TurnForfeited(p(1)), new Event.TurnStarted(p(2)));
        assertThat(g.current().id()).isEqualTo(p(2));
        assertThat(g.player(p(1)).consecutiveForfeits()).isEqualTo(1);
    }

    @Test
    void pendingBuyBecomesPass() {
        Game g = GameFixture.game(2, 1, 2);
        g.apply(p(1), new Command.Roll(), T0);                 // 0 -> 3 Christiana, unowned
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_BUY);
        Outcome out = g.tick(at(66));
        assertThat(out.events()).contains(new Event.Passed(p(1), 3), new Event.TurnForfeited(p(1)));
        assertThat(g.deed(3)).isEmpty();
        assertThat(g.current().id()).isEqualTo(p(2));
    }

    @Test
    void forfeitInJailKeepsTries() {
        Game g = GameFixture.game(2);
        g.testJail(p(1));
        g.tick(at(61));
        assertThat(g.player(p(1)).inJail()).isTrue();
        assertThat(g.player(p(1)).jailTries()).isZero();
    }

    /** p1 forfeits, p2 plays a normal turn, p1 forfeits again. */
    private Game twoForfeitsByP1(int players) {
        Game g = GameFixture.game(players, 1, 2);
        g.tick(at(61));                                        // p1 forfeits; p2's deadline is +121
        g.apply(p(2), new Command.Roll(), at(62));             // p2 -> 3
        g.apply(p(2), new Command.Pass(), at(63));
        g.apply(p(2), new Command.EndTurn(), at(64));
        if (players == 3) {
            g.tick(at(125));                                  // p3 forfeits
        }
        return g;
    }

    @Test
    void twoForfeitsInARowRemove() {
        Game g = twoForfeitsByP1(3);
        g.testGiveDeed(9, p(1), 0, false);
        Outcome out = g.tick(at(200));
        assertThat(out.events()).contains(new Event.TurnForfeited(p(1)), new Event.PlayerRemoved(p(1)));
        assertThat(g.player(p(1)).status()).isEqualTo(PlayerStatus.REMOVED);
        assertThat(g.deed(9)).isEmpty();
        assertThat(g.current().id()).isEqualTo(p(2));
    }

    @Test
    void actionResetsForfeitCount() {
        Game g = GameFixture.game(2, 1, 2, 1, 2);
        g.tick(at(61));                                        // p1 forfeits
        g.tick(at(122));                                       // p2 forfeits
        g.apply(p(1), new Command.Roll(), at(123));            // p1 acts: count resets
        g.apply(p(1), new Command.Pass(), at(124));
        g.apply(p(1), new Command.EndTurn(), at(125));
        g.tick(at(186));                                     // p2 forfeits again: removed, p1 wins
        assertThat(g.player(p(1)).consecutiveForfeits()).isZero();
        assertThat(g.player(p(1)).isActive()).isTrue();
    }

    @Test
    void hostSkipDoesNotCount() {
        Game g = GameFixture.game(3);
        g.tick(at(61));                                        // p1 forfeits, p2's turn
        Outcome out = g.apply(p(1), new Command.SkipTurn(), at(62));   // host skips p2
        assertThat(out.events()).contains(new Event.TurnSkipped(p(2)));
        assertThat(g.player(p(2)).consecutiveForfeits()).isZero();
        g.tick(at(123));                                       // p3 forfeits
        g.tick(at(184));                                       // p1 forfeits (count 1: the skip was p1 acting)
        g.tick(at(245));                                     // p2 forfeits once
        assertThat(g.player(p(2)).isActive()).isTrue();
        assertThat(g.player(p(2)).consecutiveForfeits()).isEqualTo(1);
    }

    @Test
    void removePlayerReturnsAssetsToBank() {
        Game g = GameFixture.game(3);
        g.testGiveDeed(6, p(2), 1, false);
        g.testGiveDeed(8, p(2), 1, false);
        g.testGiveDeed(9, p(2), 1, false);
        g.testSetBankHouses(29);
        g.testGiveJailCard(p(2), DeckType.MARKET_DAY);
        Outcome out = g.apply(p(1), new Command.RemovePlayer(p(2)), T0);
        assertThat(out.events()).contains(new Event.PlayerRemoved(p(2)));
        assertThat(g.deeds()).isEmpty();
        assertThat(g.bankHouses()).isEqualTo(32);
        assertThat(g.testDeck(DeckType.MARKET_DAY)).hasSize(16);
        assertThat(g.player(p(2)).cash()).isZero();
        assertThat(g.player(p(2)).status()).isEqualTo(PlayerStatus.REMOVED);
    }

    /** Review Focus 4: the creditor or a trade party is removed while business is open. */
    @Test
    void removedCreditorDebtGoesToBank() {
        Game g = GameFixture.game(3, 4, 5);
        g.testGiveDeed(9, p(2), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(2), new Command.CallRent(), at(1));
        g.apply(p(1), new Command.RemovePlayer(p(2)), at(2));
        assertThat(g.debt().orElseThrow().creditor()).isNull();
        g.apply(p(1), new Command.PayDebt(), at(3));
        assertThat(g.player(p(1)).cash()).isEqualTo(1492);
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
    }

    @Test
    void removedTradePartyCancelsTrade() {
        Game g = GameFixture.game(3);
        g.testGiveDeed(1, p(2), 0, false);
        Terms buyGap = new Terms(Set.of(), Set.of(1), 100, 0, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), buyGap), T0);
        g.apply(p(1), new Command.RemovePlayer(p(2)), at(1));
        assertThat(g.trade()).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500);
    }

    @Test
    void removedDebtorDebtWrittenOff() {
        Game g = GameFixture.game(3, 4, 5);
        g.testGiveDeed(9, p(3), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(3), new Command.CallRent(), at(1));
        g.apply(p(1), new Command.RemovePlayer(p(3)), at(2));    // creditor removed first: debt to bank
        g.testSetHost(p(2));
        g.apply(p(2), new Command.RemovePlayer(p(1)), at(3));    // now the debtor: written off
        assertThat(g.debt()).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.GAME_OVER);         // only p2 left
    }

    @Test
    void hostCannotRemoveSelf() {
        Game g = GameFixture.game(2);
        assertThatThrownBy(() -> g.apply(p(1), new Command.RemovePlayer(p(1)), T0))
                .isInstanceOf(RejectedException.class);
    }

    @Test
    void nonHostCannotSkip() {
        Game g = GameFixture.game(2);
        assertThatThrownBy(() -> g.apply(p(2), new Command.SkipTurn(), T0)).isInstanceOf(RejectedException.class);
        assertThatThrownBy(() -> g.apply(p(2), new Command.RemovePlayer(p(1)), T0)).isInstanceOf(RejectedException.class);
        assertThatThrownBy(() -> g.apply(p(2), new Command.EndGameEarly(), T0)).isInstanceOf(RejectedException.class);
    }

    @Test
    void hostRemovedByTimeoutPassesHost() {
        Game g = twoForfeitsByP1(3);
        Outcome out = g.tick(at(200));
        assertThat(out.events()).contains(new Event.HostChanged(p(2)));
        assertThat(g.host()).isEqualTo(p(2));
    }

    @Test
    void endEarlyRanksByLiquidationValue() {
        Game g = GameFixture.game(2);
        g.testSetCash(p(1), 1000);
        g.testGiveDeed(1, p(1), 0, true);
        g.testGiveDeed(6, p(1), 1, false);
        g.testGiveDeed(8, p(1), 1, false);
        g.testGiveDeed(9, p(1), 0, false);
        assertThat(Game.liquidationValue(g, p(1))).isEqualTo(1200);
        Outcome out = g.apply(p(1), new Command.EndGameEarly(), T0);
        assertThat(out.events()).containsExactly(new Event.GameOver(List.of(new Result(p(2), 1500), new Result(p(1), 1200))));
        assertThat(g.phase()).isEqualTo(Phase.GAME_OVER);
    }

    @Test
    void timerPausedDuringDebtAndTrade() {
        Game g = GameFixture.game(2);
        g.testOpenDebt(p(1), null, 10, T0);
        g.tick(at(29));
        g.apply(p(1), new Command.PayDebt(), at(29));          // deadline now +89
        Terms t = new Terms(Set.of(), Set.of(), 10, 0, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), t), at(88));
        Outcome out = g.tick(at(100));
        assertThat(out.events()).doesNotContain(new Event.TurnForfeited(p(1)));
        assertThat(g.current().id()).isEqualTo(p(1));
    }
}
