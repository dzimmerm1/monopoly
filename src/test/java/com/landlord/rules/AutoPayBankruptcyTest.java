package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;

class AutoPayBankruptcyTest {

    @Test
    void autoPayFromCashAfter30s() {
        Game g = GameFixture.game(2, 4, 5);
        g.testGiveDeed(9, p(2), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        g.apply(p(2), new Command.CallRent(), at(1));
        assertThat(g.tick(at(30)).events()).isEmpty();
        Outcome out = g.tick(at(32));
        assertThat(out.events()).containsExactly(new Event.DebtPaid(p(1), p(2), 8, true, List.of()));
        assertThat(g.player(p(1)).cash()).isEqualTo(1492);
        assertThat(g.player(p(2)).cash()).isEqualTo(1508);
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
    }

    @Test
    void autoRaiseOrderHotelsHousesThenMortgages() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(6, p(1), Rules.HOTEL, false);
        g.testGiveDeed(8, p(1), Rules.HOTEL, false);
        g.testGiveDeed(9, p(1), Rules.HOTEL, false);
        g.testGiveDeed(1, p(1), 0, false);
        g.testSetCash(p(1), 0);
        g.testOpenDebt(p(1), p(2), 100, T0);
        Outcome out = g.tick(at(31));
        Event.DebtPaid paid = out.events().stream()
                .filter(Event.DebtPaid.class::isInstance).map(Event.DebtPaid.class::cast).findFirst().orElseThrow();
        assertThat(paid.automatic()).isTrue();
        assertThat(paid.raisedBy()).first().asString().startsWith("sold 1 hotel");
        assertThat(paid.raisedBy()).noneMatch(s -> s.startsWith("mortgaged"));
        assertThat(paid.raisedBy()).containsExactly(
                "sold 1 hotel on Quarryville", "sold 1 hotel on Willow Street", "sold 1 hotel on Strasburg",
                "sold 1 house on Quarryville");
        assertThat(g.player(p(1)).cash()).isZero();
        assertThat(g.player(p(2)).cash()).isEqualTo(1600);
        assertThat(g.deed(1).orElseThrow().mortgaged()).isFalse();
    }

    @Test
    void cheapestFirst() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(1, p(1), 0, false);    // Gap 50
        g.testGiveDeed(37, p(1), 0, false);   // Lititz 340
        g.testSetCash(p(1), 0);
        g.testOpenDebt(p(1), null, 20, T0);
        Outcome out = g.tick(at(31));
        assertThat(out.events()).contains(new Event.DebtPaid(p(1), null, 20, true, List.of("mortgaged Gap")));
        assertThat(g.deed(37).orElseThrow().mortgaged()).isFalse();
        assertThat(g.player(p(1)).cash()).isEqualTo(5);
    }

    @Test
    void bankruptToPlayer() {
        Game g = GameFixture.game(3);
        g.testGiveDeed(1, p(1), 0, true);     // already mortgaged: creditor pays the 10% fee (3)
        g.testGiveDeed(3, p(1), 0, false);    // mortgaged during the raise
        g.testGiveJailCard(p(1), DeckType.MARKET_DAY);
        g.testSetCash(p(1), 10);
        g.testOpenDebt(p(1), p(2), 500, T0);
        Outcome out = g.tick(at(31));
        assertThat(out.events()).contains(new Event.Bankrupt(p(1), p(2)));
        assertThat(g.player(p(1)).status()).isEqualTo(PlayerStatus.BANKRUPT);
        assertThat(g.deed(1).orElseThrow().owner()).isEqualTo(p(2));
        assertThat(g.deed(3).orElseThrow().owner()).isEqualTo(p(2));
        assertThat(g.player(p(2)).jailCards()).containsExactly(DeckType.MARKET_DAY);
        // 10 cash + 30 from mortgaging Christiana, minus two 10% fees (3 + 3)
        assertThat(g.player(p(2)).cash()).isEqualTo(1500 + 40 - 6);
        assertThat(g.pendingMortgageDecisions(p(2))).containsExactly(1, 3);
        assertThat(g.player(p(1)).cash()).isZero();
    }

    @Test
    void bankruptToBankReturnsPropertiesUnowned() {
        Game g = GameFixture.game(3);
        g.testGiveDeed(6, p(1), 2, false);
        g.testGiveDeed(8, p(1), 2, false);
        g.testGiveDeed(9, p(1), 2, false);
        g.testSetBankHouses(26);
        g.testGiveJailCard(p(1), DeckType.TOWN_HALL);
        g.testSetCash(p(1), 0);
        g.testOpenDebt(p(1), null, 2000, T0);
        Outcome out = g.tick(at(31));
        assertThat(out.events()).contains(new Event.Bankrupt(p(1), null));
        assertThat(g.deeds()).isEmpty();
        assertThat(g.bankHouses()).isEqualTo(32);
        assertThat(g.testDeck(DeckType.TOWN_HALL)).hasSize(16);
        assertThat(g.player(p(1)).status()).isEqualTo(PlayerStatus.BANKRUPT);
        assertThat(g.phase()).isNotEqualTo(Phase.GAME_OVER);
    }

    @Test
    void bankruptCurrentPlayerPassesTurn() {
        Game g = GameFixture.game(3);
        g.testSetCash(p(1), 0);
        g.testOpenDebt(p(1), null, 100, T0);
        Outcome out = g.tick(at(31));
        assertThat(out.events()).contains(new Event.TurnStarted(p(2)));
        assertThat(g.current().id()).isEqualTo(p(2));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
    }

    @Test
    void lastPlayerStandingWins() {
        Game g = GameFixture.game(2);
        g.testSetCash(p(1), 0);
        g.testOpenDebt(p(1), p(2), 100, T0);
        Outcome out = g.tick(at(31));
        assertThat(g.phase()).isEqualTo(Phase.GAME_OVER);
        Event.GameOver over = out.events().stream()
                .filter(Event.GameOver.class::isInstance).map(Event.GameOver.class::cast).findFirst().orElseThrow();
        assertThat(over.results().get(0)).isEqualTo(new Result(p(2), 1500));
        assertThat(over.results()).extracting(Result::player).containsExactly(p(2), p(1));
    }
}
