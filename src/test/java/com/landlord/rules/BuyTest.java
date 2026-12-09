package com.landlord.rules;

import org.junit.jupiter.api.Test;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BuyTest {

    private Game landOnStrasburg() {
        Game g = GameFixture.game(2, 4, 5);       // 0 -> 9 Strasburg
        g.apply(p(1), new Command.Roll(), T0);
        return g;
    }

    @Test
    void landingOnUnownedStreetAsksToBuy() {
        assertThat(landOnStrasburg().phase()).isEqualTo(Phase.AWAITING_BUY);
    }

    @Test
    void buyTransfersOwnershipAndCash() {
        Game g = landOnStrasburg();
        Outcome out = g.apply(p(1), new Command.Buy(), T0);
        assertThat(g.deed(9)).hasValueSatisfying(d -> assertThat(d.owner()).isEqualTo(p(1)));
        assertThat(g.player(p(1)).cash()).isEqualTo(1380);
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        assertThat(out.events()).contains(new Event.Bought(p(1), 9, 120));
    }

    @Test
    void cannotBuyWithoutCash() {
        Game g = landOnStrasburg();
        g.testSetCash(p(1), 100);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Buy(), T0))
                .isInstanceOf(RejectedException.class).hasMessageContaining("not enough cash");
        assertThat(g.deed(9)).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_BUY);
    }

    @Test
    void passLeavesItWithBankAndNoAuction() {
        Game g = landOnStrasburg();
        Outcome out = g.apply(p(1), new Command.Pass(), T0);
        assertThat(g.deed(9)).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        assertThat(out.events()).containsExactly(new Event.Passed(p(1), 9));
    }

    @Test
    void routesAndUtilitiesCanBeBought() {
        Game g = GameFixture.game(2, 2, 3, 3, 4);  // 0 -> 5 Route 30, then 5 -> 12 Electric
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(1), new Command.Buy(), T0);
        g.apply(p(1), new Command.EndTurn(), T0);
        g.testSetPosition(p(2), 5);
        g.apply(p(2), new Command.Roll(), T0.plusSeconds(10));
        g.apply(p(2), new Command.Buy(), T0.plusSeconds(10));
        assertThat(g.deed(5).orElseThrow().owner()).isEqualTo(p(1));
        assertThat(g.deed(12).orElseThrow().owner()).isEqualTo(p(2));
        assertThat(g.player(p(2)).cash()).isEqualTo(1360);
    }

    @Test
    void otherPlayerCannotBuy() {
        Game g = landOnStrasburg();
        assertThatThrownBy(() -> g.apply(p(2), new Command.Buy(), T0)).isInstanceOf(RejectedException.class);
    }
}
