package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardsTaxJailTest {

    /** A game where the next card drawn from {@code deck} is card {@code number}. */
    private static GameFixture withTopCard(int players, DeckType deck, int number, int... dice) {
        GameFixture f = GameFixture.of(players, dice);
        f.game.testPutCardOnTop(deck, number);
        return f;
    }

    @Test
    void marketDayAdvanceToStart() {
        Game g = withTopCard(2, DeckType.MARKET_DAY, 1, 3, 4).game;   // 0 -> 7 Market Day
        Outcome out = g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isZero();
        assertThat(g.player(p(1)).cash()).isEqualTo(1700);
        assertThat(out.events()).contains(new Event.CardDrawn(p(1), DeckType.MARKET_DAY, 1,
                "First in line at Central Market. Advance to Start and collect $200."));
    }

    @Test
    void drawnCardGoesToBottom() {
        Game g = withTopCard(2, DeckType.MARKET_DAY, 1, 3, 4).game;
        g.apply(p(1), new Command.Roll(), T0);
        List<Card> deck = g.testDeck(DeckType.MARKET_DAY);
        assertThat(deck).hasSize(16);
        assertThat(deck.get(15).number()).isEqualTo(1);
    }

    @Test
    void goBackThreeThenCountyTax() {
        Game g = withTopCard(2, DeckType.MARKET_DAY, 8, 3, 4).game;
        Outcome out = g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(4);
        assertThat(g.player(p(1)).cash()).isEqualTo(1320);
        assertThat(out.events()).contains(new Event.TaxPaid(p(1), 180), new Event.Moved(p(1), 7, 4, false));
    }

    @Test
    void nearestRouteOpensRentWindow() {
        Game g = withTopCard(2, DeckType.MARKET_DAY, 6, 3, 4).game;
        g.testGiveDeed(15, p(2), 0, false);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(15);
        assertThat(g.rentWindow()).hasValueSatisfying(w -> assertThat(w.owner()).isEqualTo(p(2)));
    }

    @Test
    void advancePastStartPays() {
        Game g = withTopCard(2, DeckType.MARKET_DAY, 3, 2, 3).game;
        g.testSetPosition(p(1), 31);                                     // 31 -> 36 Market Day
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(26);
        assertThat(g.player(p(1)).cash()).isEqualTo(1700);
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_BUY);
    }

    @Test
    void jailFreeKeptAndReturned() {
        GameFixture f = withTopCard(2, DeckType.MARKET_DAY, 10, 3, 4, 1, 2);
        Game g = f.game;
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).jailCards()).containsExactly(DeckType.MARKET_DAY);
        assertThat(g.testDeck(DeckType.MARKET_DAY)).hasSize(15);
        g.apply(p(1), new Command.EndTurn(), at(1));
        g.testJail(p(1));
        g.testSetCurrent(p(1));
        Outcome out = g.apply(p(1), new Command.UseJailCard(), at(2));
        assertThat(g.player(p(1)).inJail()).isFalse();
        assertThat(g.player(p(1)).jailCards()).isEmpty();
        assertThat(g.testDeck(DeckType.MARKET_DAY)).hasSize(16);
        assertThat(g.testDeck(DeckType.MARKET_DAY).get(15).number()).isEqualTo(10);
        assertThat(out.events()).contains(new Event.LeftJail(p(1), "card"));
    }

    @Test
    void repairsCharge() {
        Game g = withTopCard(2, DeckType.TOWN_HALL, 16, 1, 1).game;    // 0 -> 2 Town Hall
        g.testGiveDeed(6, p(1), 1, false);
        g.testGiveDeed(8, p(1), 1, false);
        g.testGiveDeed(9, p(1), Rules.HOTEL, false);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1500 - (2 * 40 + 115));
    }

    /** Review Focus 5: an unaffordable "pay each player" card becomes one debt to the bank. */
    @Test
    void payEachPlayerUnaffordableOwesBank() {
        Game g = withTopCard(4, DeckType.MARKET_DAY, 14, 3, 4).game;
        g.testSetCash(p(1), 30);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.debt()).hasValueSatisfying(d -> {
            assertThat(d.creditor()).isNull();
            assertThat(d.amount()).isEqualTo(75);
        });
        assertThat(g.player(p(2)).cash()).isEqualTo(1500);
        g.testSetCash(p(1), 100);
        g.apply(p(1), new Command.PayDebt(), at(1));
        assertThat(g.player(p(1)).cash()).isEqualTo(25);
        assertThat(g.player(p(2)).cash()).isEqualTo(1525);
        assertThat(g.player(p(3)).cash()).isEqualTo(1525);
        assertThat(g.player(p(4)).cash()).isEqualTo(1525);
    }

    @Test
    void payEachPlayerAffordable() {
        Game g = withTopCard(3, DeckType.MARKET_DAY, 14, 3, 4).game;
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).cash()).isEqualTo(1450);
        assertThat(g.player(p(2)).cash()).isEqualTo(1525);
    }

    @Test
    void collectFromEachPlayerQueuesDebtsForThoseShort() {
        Game g = withTopCard(3, DeckType.TOWN_HALL, 9, 1, 1).game;     // 0 -> 2 Town Hall
        g.testSetCash(p(3), 5);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(2)).cash()).isEqualTo(1490);
        assertThat(g.player(p(1)).cash()).isEqualTo(1510);
        assertThat(g.debt()).hasValueSatisfying(d -> {
            assertThat(d.debtor()).isEqualTo(p(3));
            assertThat(d.creditor()).isEqualTo(p(1));
            assertThat(d.amount()).isEqualTo(10);
        });
    }

    @Test
    void jailThreeFailedRollsPays50AndMoves() {
        Game g = GameFixture.game(2, 1, 2, 1, 2, 1, 2);
        g.testJail(p(1));
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).inJail()).isTrue();
        g.apply(p(1), new Command.EndTurn(), at(1));
        g.testSetCurrent(p(1));
        g.apply(p(1), new Command.Roll(), at(2));
        g.apply(p(1), new Command.EndTurn(), at(3));
        g.testSetCurrent(p(1));
        Outcome out = g.apply(p(1), new Command.Roll(), at(4));
        assertThat(g.player(p(1)).inJail()).isFalse();
        assertThat(g.player(p(1)).cash()).isEqualTo(1450);
        assertThat(g.player(p(1)).position()).isEqualTo(13);
        assertThat(out.events()).contains(new Event.LeftJail(p(1), "paid after 3 tries"));
    }

    @Test
    void jailDoublesLeaveWithoutRollAgain() {
        Game g = GameFixture.game(2, 2, 2);
        g.testJail(p(1));
        Outcome out = g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).inJail()).isFalse();
        assertThat(g.player(p(1)).position()).isEqualTo(14);
        assertThat(out.events()).contains(new Event.LeftJail(p(1), "doubles"));
        g.apply(p(1), new Command.Pass(), T0);
        assertThatThrownBy(() -> g.apply(p(1), new Command.Roll(), T0)).isInstanceOf(RejectedException.class);
        g.apply(p(1), new Command.EndTurn(), T0);
    }

    @Test
    void payJailFineThenRoll() {
        Game g = GameFixture.game(2, 1, 2);
        g.testJail(p(1));
        g.apply(p(1), new Command.PayJailFine(), T0);
        assertThat(g.player(p(1)).inJail()).isFalse();
        assertThat(g.player(p(1)).cash()).isEqualTo(1450);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(13);
    }

    @Test
    void cannotPayFineAfterRolling() {
        Game g = GameFixture.game(2, 1, 2);
        g.testJail(p(1));
        g.apply(p(1), new Command.Roll(), T0);
        assertThatThrownBy(() -> g.apply(p(1), new Command.PayJailFine(), T0)).isInstanceOf(RejectedException.class);
    }

    @Test
    void goToJailSpaceNoPassStart() {
        Game g = GameFixture.game(2, 1, 2);
        g.testSetPosition(p(1), 27);
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).position()).isEqualTo(10);
        assertThat(g.player(p(1)).inJail()).isTrue();
        assertThat(g.player(p(1)).cash()).isEqualTo(1500);
    }

    @Test
    void goToJailCardDropsRollAgain() {
        Game g = withTopCard(2, DeckType.MARKET_DAY, 9, 3, 3).game;
        g.testSetPosition(p(1), 1);                                      // 1 -> 7 Market Day
        g.apply(p(1), new Command.Roll(), T0);
        assertThat(g.player(p(1)).inJail()).isTrue();
        assertThatThrownBy(() -> g.apply(p(1), new Command.Roll(), T0)).isInstanceOf(RejectedException.class);
    }
}
