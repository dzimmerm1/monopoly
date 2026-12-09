package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BuildingsTest {

    /** p1 owns the whole light-blue group (6, 8, 9) at the given building levels. */
    private Game lightBlue(int a, int b, int c) {
        Game g = GameFixture.game(2);
        g.testGiveDeed(6, p(1), a, false);
        g.testGiveDeed(8, p(1), b, false);
        g.testGiveDeed(9, p(1), c, false);
        return g;
    }

    private int buildings(Game g, int space) {
        return g.deed(space).orElseThrow().buildings();
    }

    @Test
    void buildEvenly() {
        Game g = lightBlue(0, 0, 0);
        Outcome out = g.apply(p(1), new Command.Build(Map.of(6, 1, 8, 1, 9, 1)), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500 - 150);
        assertThat(g.bankHouses()).isEqualTo(29);
        assertThat(out.events()).containsExactly(new Event.Built(p(1), ColorGroup.LIGHT_BLUE, 3, 0, 150));
    }

    @Test
    void buildSeveralRounds() {
        Game g = lightBlue(0, 0, 0);
        g.apply(p(1), new Command.Build(Map.of(6, 2, 8, 2, 9, 1)), T0);
        assertThat(buildings(g, 6)).isEqualTo(2);
        assertThat(buildings(g, 8)).isEqualTo(2);
        assertThat(buildings(g, 9)).isEqualTo(1);
    }

    @Test
    void unevenBuildRejected() {
        Game g = lightBlue(0, 0, 0);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Build(Map.of(9, 2)), T0))
                .isInstanceOf(RejectedException.class).hasMessageContaining("evenly");
        assertThat(buildings(g, 9)).isZero();
        assertThat(g.player(p(1)).cash()).isEqualTo(1500);
        assertThat(g.bankHouses()).isEqualTo(32);
    }

    @Test
    void unaffordableBatchRejectedWhole() {
        Game g = lightBlue(0, 0, 0);
        g.testSetCash(p(1), 120);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Build(Map.of(6, 1, 8, 1, 9, 1)), T0))
                .isInstanceOf(RejectedException.class).hasMessageContaining("not enough cash");
        assertThat(buildings(g, 6)).isZero();
    }

    @Test
    void hotelSwapsFourHouses() {
        Game g = lightBlue(4, 4, 4);
        g.testSetBankHouses(20);
        g.apply(p(1), new Command.Build(Map.of(9, 1)), T0);
        assertThat(buildings(g, 9)).isEqualTo(Rules.HOTEL);
        assertThat(g.bankHotels()).isEqualTo(11);
        assertThat(g.bankHouses()).isEqualTo(24);
    }

    @Test
    void cannotBuildWithMortgageInGroup() {
        Game g = lightBlue(0, 0, 0);
        g.testGiveDeed(8, p(1), 0, true);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Build(Map.of(6, 1)), T0))
                .isInstanceOf(RejectedException.class);
    }

    @Test
    void cannotBuildWithoutFullGroup() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(6, p(1), 0, false);
        g.testGiveDeed(8, p(1), 0, false);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Build(Map.of(6, 1)), T0))
                .isInstanceOf(RejectedException.class);
    }

    @Test
    void cannotBuildOffTurn() {
        Game g = lightBlue(0, 0, 0);
        assertThatThrownBy(() -> g.apply(p(2), new Command.Build(Map.of(6, 1)), T0))
                .isInstanceOf(RejectedException.class);
    }

    @Test
    void sellMustBeEven() {
        Game g = lightBlue(3, 3, 2);
        g.apply(p(1), new Command.SellBuilding(8), T0);
        assertThat(buildings(g, 8)).isEqualTo(2);

        Game h = lightBlue(3, 2, 2);
        assertThatThrownBy(() -> h.apply(p(1), new Command.SellBuilding(8), T0))
                .isInstanceOf(RejectedException.class);
    }

    @Test
    void sellRefundsHalf() {
        Game g = lightBlue(1, 1, 1);
        g.testSetBankHouses(29);
        Outcome out = g.apply(p(1), new Command.SellBuilding(9), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1525);
        assertThat(g.bankHouses()).isEqualTo(30);
        assertThat(out.events()).containsExactly(new Event.BuildingsSold(p(1), ColorGroup.LIGHT_BLUE, 1, 0, 25));
    }

    @Test
    void sellGroupSellsEverythingEvenly() {
        Game g = lightBlue(3, 3, 2);
        g.testSetBankHouses(24);
        Outcome out = g.apply(p(1), new Command.SellGroup(ColorGroup.LIGHT_BLUE), T0);
        assertThat(buildings(g, 6) + buildings(g, 8) + buildings(g, 9)).isZero();
        assertThat(g.bankHouses()).isEqualTo(32);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500 + 8 * 25);
        assertThat(out.events()).containsExactly(new Event.BuildingsSold(p(1), ColorGroup.LIGHT_BLUE, 8, 0, 200));
    }

    @Test
    void bankOutOfHouses() {
        Game g = lightBlue(0, 0, 0);
        g.testSetBankHouses(0);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Build(Map.of(6, 1)), T0))
                .isInstanceOf(RejectedException.class).hasMessageContaining("bank is out of houses");
    }

    /** Review Focus 3: breaking hotels when the bank has fewer than 4 houses. */
    @Test
    void hotelBreakWithShortSupply() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(16, p(1), Rules.HOTEL, false);
        g.testGiveDeed(18, p(1), Rules.HOTEL, false);
        g.testGiveDeed(19, p(1), Rules.HOTEL, false);
        g.testSetBankHouses(2);
        g.testSetBankHotels(9);
        g.apply(p(1), new Command.SellBuilding(16), T0);
        assertThat(buildings(g, 16)).isEqualTo(1);
        assertThat(buildings(g, 18)).isEqualTo(1);
        assertThat(buildings(g, 19)).isZero();
        assertThat(g.bankHouses()).isZero();
        assertThat(g.bankHotels()).isEqualTo(12);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500 + (15 - 2) * 100 / 2);
    }

    @Test
    void hotelBreakWithFourHousesInBankIsNormal() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(16, p(1), Rules.HOTEL, false);
        g.testGiveDeed(18, p(1), Rules.HOTEL, false);
        g.testGiveDeed(19, p(1), Rules.HOTEL, false);
        g.testSetBankHouses(5);
        g.apply(p(1), new Command.SellBuilding(16), T0);
        assertThat(buildings(g, 16)).isEqualTo(4);
        assertThat(g.bankHouses()).isEqualTo(1);
    }

    @Test
    void debtorMaySellOffTurn() {
        Game g = GameFixture.game(2, 4, 5);
        g.testGiveDeed(9, p(2), 0, false);
        g.testGiveDeed(16, p(1), 1, false);
        g.testGiveDeed(18, p(1), 1, false);
        g.testGiveDeed(19, p(1), 1, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(1), new Command.EndTurn(), T0.plusSeconds(1));
        g.apply(p(2), new Command.CallRent(), T0.plusSeconds(2));
        g.apply(p(1), new Command.SellBuilding(16), T0.plusSeconds(3));
        assertThat(buildings(g, 16)).isZero();
    }
}
