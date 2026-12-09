package com.landlord.rules;

import org.junit.jupiter.api.Test;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TurnTest {

    @Test
    void startGivesEachPlayer1500AtStart() {
        Game g = GameFixture.game(3);
        assertThat(g.players()).allSatisfy(pl -> {
            assertThat(pl.cash()).isEqualTo(1500);
            assertThat(pl.position()).isZero();
        });
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(g.current().id()).isEqualTo(p(1));
        assertThat(g.turnDeadline()).isEqualTo(T0.plusSeconds(30));
    }

    @Test
    void rollMovesByDiceTotal() {
        Game g = GameFixture.game(2, 3, 5);
        Outcome out = g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(8);
        assertThat(out.events()).contains(new Event.DiceRolled(p(1), 3, 5), new Event.Moved(p(1), 0, 8, false));
    }

    @Test
    void passingStartPays200() {
        Game g = GameFixture.game(2, 1, 2);
        g.testSetPosition(p(1), 38);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(1);
        assertThat(g.player(p(1)).cash()).isEqualTo(1700);
    }

    @Test
    void doublesAllowRollAgainAndBlockEndTurn() {
        Game g = GameFixture.game(2, 2, 2, 1, 2);
        g.testSetPosition(p(1), 16); // lands on 20, Free Parking
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        assertThatThrownBy(() -> g.apply(p(1), new Command.EndTurn(), T0))
                .isInstanceOf(RejectedException.class);
        g.apply(p(1), new Command.Roll(), T0.plusSeconds(1));
        assertThat(g.player(p(1)).position()).isEqualTo(23);
    }

    @Test
    void threeDoublesGoToJail() {
        Game g = GameFixture.game(2, 2, 2, 5, 5, 3, 3);
        g.testSetPosition(p(1), 6);
        g.apply(p(1), new Command.Roll(), T0);          // 10, just visiting
        g.apply(p(1), new Command.Roll(), T0);          // 20, Free Parking
        g.apply(p(1), new Command.Roll(), T0);          // third double -> jail
        assertThat(g.player(p(1)).position()).isEqualTo(10);
        assertThat(g.player(p(1)).inJail()).isTrue();
        assertThatThrownBy(() -> g.apply(p(1), new Command.Roll(), T0)).isInstanceOf(RejectedException.class);
    }

    @Test
    void onlyCurrentPlayerMayRoll() {
        Game g = GameFixture.game(2, 3, 4);
        assertThatThrownBy(() -> g.apply(p(2), new Command.Roll(), T0))
                .isInstanceOf(RejectedException.class)
                .hasMessageContaining("not your turn");
    }

    @Test
    void endTurnPassesToNextActivePlayer() {
        Game g = GameFixture.game(3, 1, 2);
        g.testSetPosition(p(1), 17); // lands on 20, Free Parking
        g.apply(p(1), new Command.Roll(), T0);
        Outcome out = g.apply(p(1), new Command.EndTurn(), T0);
        assertThat(g.current().id()).isEqualTo(p(2));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(out.events()).contains(new Event.TurnEnded(p(1)), new Event.TurnStarted(p(2)));
    }
}
