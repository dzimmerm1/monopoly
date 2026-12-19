package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The host's Pause game and Resume game: every timer stops, and carries on from where it stopped. */
class PauseTest {

    @Test
    void hostPausesAndResumes() {
        Game g = GameFixture.game(2);
        Outcome paused = g.apply(p(1), new Command.PauseGame(), at(5));
        assertThat(paused.events()).containsExactly(new Event.GamePaused(p(1)));
        assertThat(g.paused()).isTrue();
        assertThat(g.pausedAt()).hasValue(at(5));

        Outcome resumed = g.apply(p(1), new Command.ResumeGame(), at(9));
        assertThat(resumed.events()).containsExactly(new Event.GameResumed(p(1)));
        assertThat(g.paused()).isFalse();
        assertThat(g.pausedAt()).isEmpty();
    }

    @Test
    void onlyTheHostPausesOrResumes() {
        Game g = GameFixture.game(2);
        assertThatThrownBy(() -> g.apply(p(2), new Command.PauseGame(), T0))
                .isInstanceOf(RejectedException.class).hasMessage("only the host can do that");
        g.apply(p(1), new Command.PauseGame(), T0);
        assertThatThrownBy(() -> g.apply(p(2), new Command.ResumeGame(), at(1)))
                .isInstanceOf(RejectedException.class).hasMessage("only the host can do that");
        assertThat(g.paused()).isTrue();
    }

    @Test
    void resumeNeedsAPausedGame() {
        Game g = GameFixture.game(2);
        assertThatThrownBy(() -> g.apply(p(1), new Command.ResumeGame(), T0))
                .isInstanceOf(RejectedException.class).hasMessage("the game isn't paused");
    }

    @Test
    void everyOtherCommandIsRefusedWhilePaused() {
        Game g = GameFixture.game(2, 4, 5);
        g.apply(p(1), new Command.PauseGame(), T0);
        for (Command c : List.of(new Command.Roll(), new Command.Touch(), new Command.PauseGame(),
                new Command.SkipTurn(), new Command.RemovePlayer(p(2)))) {
            assertThatThrownBy(() -> g.apply(p(1), c, at(1)))
                    .isInstanceOf(RejectedException.class).hasMessage("the game is paused");
        }
        assertThatThrownBy(() -> g.apply(p(2), new Command.Touch(), at(1)))
                .isInstanceOf(RejectedException.class).hasMessage("the game is paused");
        assertThat(g.player(p(1)).position()).isZero();
    }

    @Test
    void hostMayEndThePausedGame() {
        Game g = GameFixture.game(2);
        g.apply(p(1), new Command.PauseGame(), T0);
        g.apply(p(1), new Command.EndGameEarly(), at(1));
        assertThat(g.phase()).isEqualTo(Phase.GAME_OVER);
        assertThat(g.paused()).isFalse();
    }

    @Test
    void tickDoesNothingWhilePaused() {
        Game g = GameFixture.game(2);
        g.apply(p(1), new Command.PauseGame(), at(10));
        assertThat(g.tick(at(500)).events()).isEmpty();
        assertThat(g.current().id()).isEqualTo(p(1));
    }

    @Test
    void turnTimerCarriesOnAfterResume() {
        Game g = GameFixture.game(2);                          // p1's turn, due at +60
        g.apply(p(1), new Command.PauseGame(), at(50));        // the host's own move doesn't restart it
        g.apply(p(1), new Command.ResumeGame(), at(150));
        assertThat(g.turnDeadline()).isEqualTo(at(160));
        assertThat(g.tick(at(159)).events()).isEmpty();
        assertThat(g.tick(at(161)).events()).contains(new Event.TurnForfeited(p(1)));
    }

    @Test
    void debtDeadlineCarriesOnAfterResume() {
        Game g = GameFixture.game(2);
        g.testOpenDebt(p(1), p(2), 100, T0);                   // due at +30; p1 is the host and the debtor
        g.apply(p(1), new Command.PauseGame(), at(10));
        g.apply(p(1), new Command.ResumeGame(), at(50));
        assertThat(g.debt().orElseThrow().deadline()).isEqualTo(at(70));
    }

    @Test
    void tradeDeadlineCarriesOnAfterResume() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(1, p(2), 0, false);
        g.apply(p(1), new Command.ProposeTrade(p(2), new Terms(Set.of(), Set.of(1), 100, 0, List.of(), List.of())), T0);
        g.apply(p(1), new Command.PauseGame(), at(5));
        g.apply(p(1), new Command.ResumeGame(), at(105));
        assertThat(g.trade().orElseThrow().deadline()).isEqualTo(at(130));
        assertThat(g.tick(at(129)).events()).isEmpty();
        assertThat(g.tick(at(131)).events()).contains(new Event.TradeDeclined(p(2), true));
    }

    @Test
    void mortgageDecisionCarriesOnAfterResume() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(1, p(2), 0, true);
        g.transferDeedForTest(1, p(1), T0);                    // p1 decides by +30, fee paid from cash
        g.apply(p(1), new Command.PauseGame(), at(10));
        g.apply(p(1), new Command.ResumeGame(), at(60));
        g.tick(at(75));
        assertThat(g.pendingMortgageDecisions(p(1))).containsExactly(1);
        g.tick(at(81));
        assertThat(g.pendingMortgageDecisions(p(1))).isEmpty();
    }

    @Test
    void rollCountdownCarriesOnAfterResume() {
        Game g = GameFixture.game(2, 4, 5);
        g.testGiveDeed(9, p(2), 0, false);
        g.apply(p(1), new Command.Roll(), T0);                 // lands on p2's Strasburg: roll allowed at +10
        g.apply(p(1), new Command.PauseGame(), at(2));
        g.apply(p(1), new Command.ResumeGame(), at(52));
        assertThat(g.rollAllowedAt()).hasValue(at(60));
        g.apply(p(2), new Command.CallRent(), at(55));         // the window is still open
        assertThat(g.debt()).isPresent();
    }

    @Test
    void legalActionsWhilePaused() {
        Game g = GameFixture.game(2);
        LegalActions hostBefore = g.legalActions(p(1), T0);
        assertThat(hostBefore.canPause()).isTrue();
        assertThat(hostBefore.canResume()).isFalse();
        assertThat(g.legalActions(p(2), T0).canPause()).isFalse();

        g.apply(p(1), new Command.PauseGame(), T0);
        LegalActions host = g.legalActions(p(1), at(1));
        assertThat(host.canPause()).isFalse();
        assertThat(host.canResume()).isTrue();
        assertThat(host.canEndGame()).isTrue();
        assertThat(host.isHost()).isTrue();
        assertThat(host.canRoll()).isFalse();
        assertThat(host.canSkipTurn()).isFalse();
        assertThat(host.removable()).isEmpty();
        LegalActions other = g.legalActions(p(2), at(1));
        assertThat(other.canResume()).isFalse();
        assertThat(other.canRoll()).isFalse();
    }
}
