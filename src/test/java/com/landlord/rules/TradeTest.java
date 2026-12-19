package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TradeTest {

    /** p1 gives Strasburg (9) and $50 for p2's Lititz (37). */
    private static final Terms STRASBURG_FOR_LITITZ =
            new Terms(Set.of(9), Set.of(37), 50, 0, List.of(), List.of());

    private Game twoOwners() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(9, p(1), 0, false);
        g.testGiveDeed(37, p(2), 0, false);
        return g;
    }

    @Test
    void onlyCurrentPlayerMayPropose() {
        Game g = twoOwners();
        Terms reverse = new Terms(Set.of(37), Set.of(9), 0, 0, List.of(), List.of());
        assertThatThrownBy(() -> g.apply(p(2), new Command.ProposeTrade(p(1), reverse), T0))
                .isInstanceOf(RejectedException.class);
    }

    @Test
    void acceptSwapsPropertyAndCash() {
        Game g = twoOwners();
        Outcome opened = g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0);
        assertThat(opened.events()).containsExactly(new Event.TradeOpened(p(1), p(2)));
        assertThat(g.phase()).isEqualTo(Phase.TRADE_OPEN);
        Outcome done = g.apply(p(2), new Command.AcceptTrade(), at(5));
        assertThat(g.deed(9).orElseThrow().owner()).isEqualTo(p(2));
        assertThat(g.deed(37).orElseThrow().owner()).isEqualTo(p(1));
        assertThat(g.player(p(1)).cash()).isEqualTo(1450);
        assertThat(g.player(p(2)).cash()).isEqualTo(1550);
        assertThat(done.events()).contains(new Event.TradeCompleted(p(1), p(2), STRASBURG_FOR_LITITZ));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(g.trade()).isEmpty();
    }

    @Test
    void counterGoesBackToTrader() {
        Game g = twoOwners();
        g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0);
        Terms counter = new Terms(Set.of(9), Set.of(37), 100, 0, List.of(), List.of());
        Outcome out = g.apply(p(2), new Command.CounterTrade(counter), at(5));
        assertThat(out.events()).containsExactly(new Event.TradeCountered(p(2)));
        TradeOffer offer = g.trade().orElseThrow();
        assertThat(offer.awaiting()).isEqualTo(p(1));
        assertThat(offer.trader()).isEqualTo(p(1));
        assertThat(offer.terms()).isEqualTo(counter);
        assertThat(offer.deadline()).isEqualTo(at(35));
        assertThatThrownBy(() -> g.apply(p(2), new Command.AcceptTrade(), at(6))).isInstanceOf(RejectedException.class);
        g.apply(p(1), new Command.AcceptTrade(), at(7));
        assertThat(g.player(p(1)).cash()).isEqualTo(1400);
    }

    @Test
    void unansweredOfferAutoDeclines() {
        Game g = twoOwners();
        g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0);
        assertThat(g.tick(at(29)).events()).isEmpty();
        Outcome out = g.tick(at(31));
        assertThat(out.events()).containsExactly(new Event.TradeDeclined(p(2), true));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(g.turnDeadline()).isEqualTo(at(91));
    }

    @Test
    void declineRestoresPhase() {
        Game g = twoOwners();
        g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0);
        Outcome out = g.apply(p(2), new Command.DeclineTrade(), at(4));
        assertThat(out.events()).containsExactly(new Event.TradeDeclined(p(2), false));
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
        assertThat(g.deed(9).orElseThrow().owner()).isEqualTo(p(1));
    }

    @Test
    void cannotOfferPropertyInBuiltGroup() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(6, p(1), 1, false);
        g.testGiveDeed(8, p(1), 1, false);
        g.testGiveDeed(9, p(1), 1, false);
        g.testGiveDeed(37, p(2), 0, false);
        assertThatThrownBy(() -> g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0))
                .isInstanceOf(RejectedException.class).hasMessageContaining("buildings");
    }

    @Test
    void cannotOfferOthersPropertyOrMoreCashThanHeld() {
        Game g = twoOwners();
        Terms notMine = new Terms(Set.of(37), Set.of(), 0, 0, List.of(), List.of());
        assertThatThrownBy(() -> g.apply(p(1), new Command.ProposeTrade(p(2), notMine), T0))
                .isInstanceOf(RejectedException.class);
        Terms tooMuch = new Terms(Set.of(), Set.of(37), 2000, 0, List.of(), List.of());
        assertThatThrownBy(() -> g.apply(p(1), new Command.ProposeTrade(p(2), tooMuch), T0))
                .isInstanceOf(RejectedException.class);
    }

    /** Review Focus 2: the deal is checked again when accepted, and a stale one changes nothing. */
    @Test
    void staleTradeRejectedAtomically() {
        Game g = twoOwners();
        Terms buyFor200 = new Terms(Set.of(9), Set.of(), 0, 200, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), buyFor200), T0);
        g.testSetCash(p(2), 150);
        assertThatThrownBy(() -> g.apply(p(2), new Command.AcceptTrade(), at(3)))
                .isInstanceOf(RejectedException.class).hasMessageContaining("not enough cash");
        assertThat(g.deed(9).orElseThrow().owner()).isEqualTo(p(1));
        assertThat(g.player(p(1)).cash()).isEqualTo(1500);
        assertThat(g.player(p(2)).cash()).isEqualTo(150);
        assertThat(g.trade()).isPresent();
    }

    @Test
    void acceptRejectedWhenFeeUnaffordable() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(37, p(1), 0, true);                     // mortgage 170, fee 17
        Terms sell = new Terms(Set.of(37), Set.of(), 0, 100, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), sell), T0);
        g.testSetCash(p(2), 110);
        assertThatThrownBy(() -> g.apply(p(2), new Command.AcceptTrade(), at(3)))
                .isInstanceOf(RejectedException.class);
        assertThat(g.deed(37).orElseThrow().owner()).isEqualTo(p(1));
    }

    @Test
    void mortgagedPropertyTradeChargesFeeAndAsks() {
        Game g = GameFixture.game(2);
        g.testGiveDeed(37, p(1), 0, true);
        Terms sell = new Terms(Set.of(37), Set.of(), 0, 100, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), sell), T0);
        g.apply(p(2), new Command.AcceptTrade(), at(3));
        assertThat(g.player(p(2)).cash()).isEqualTo(1500 - 100 - 17);
        assertThat(g.pendingMortgageDecisions(p(2))).containsExactly(37);
        assertThat(g.phase()).isEqualTo(Phase.MORTGAGE_DECISION);
    }

    @Test
    void jailCardTradable() {
        Game g = GameFixture.game(2);
        g.testGiveJailCard(p(1), DeckType.TOWN_HALL);
        Terms sellCard = new Terms(Set.of(), Set.of(), 0, 40, List.of(DeckType.TOWN_HALL), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), sellCard), T0);
        g.apply(p(2), new Command.AcceptTrade(), at(2));
        assertThat(g.player(p(1)).jailCards()).isEmpty();
        assertThat(g.player(p(2)).jailCards()).containsExactly(DeckType.TOWN_HALL);
        assertThat(g.player(p(1)).cash()).isEqualTo(1540);
    }

    @Test
    void cannotTradeWithYourself() {
        Game g = twoOwners();
        assertThatThrownBy(() -> g.apply(p(1), new Command.ProposeTrade(p(1), STRASBURG_FOR_LITITZ), T0))
                .isInstanceOf(RejectedException.class);
    }

    // ------------------------------------------------------------------ ruling R11: an unfunded offer is cancelled

    /**
     * Review Focus 1, in normal play: the trader offers $1200, then pays rent that a third player calls during
     * the trade. The offer is cancelled at once, so the partner's Accept never turns off and nobody is told why.
     */
    @Test
    void traderPayingRentBelowOfferCancelsTrade() {
        Game g = GameFixture.game(3, 4, 5);                    // p1 rolls 9: Strasburg
        g.testGiveDeed(6, p(3), 5, false);
        g.testGiveDeed(8, p(3), 5, false);
        g.testGiveDeed(9, p(3), 5, false);                     // hotel rent 510
        g.apply(p(1), new Command.Roll(), T0);
        Terms gift = new Terms(Set.of(), Set.of(), 1200, 0, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), gift), at(1));
        assertThat(g.legalActions(p(2), at(1)).canAcceptTrade()).isTrue();

        Outcome called = g.apply(p(3), new Command.CallRent(), at(2));
        assertThat(called.events()).noneMatch(e -> e instanceof Event.TradeCancelled);
        assertThat(g.trade()).isPresent();
        assertThat(g.legalActions(p(2), at(2)).canAcceptTrade()).isTrue();

        Outcome paid = g.apply(p(1), new Command.PayDebt(), at(3));

        assertThat(g.player(p(1)).cash()).isEqualTo(990);
        assertThat(paid.events()).containsSubsequence(
                new Event.DebtPaid(p(1), p(3), 510, false, List.of()), new Event.TradeCancelled(p(1), p(2)));
        assertThat(g.trade()).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_END);
        assertThat(g.player(p(2)).cash()).isEqualTo(1500);
    }

    /** The reverse: after Sam's counter, Sam's cash drops below what he offers; Dean is never told Sam is short. */
    @Test
    void counterOffererShortCancelsOnTick() {
        Game g = twoOwners();
        g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0);
        Terms samPays300 = new Terms(Set.of(9), Set.of(), 0, 300, List.of(), List.of());
        g.apply(p(2), new Command.CounterTrade(samPays300), at(1));
        g.testSetCash(p(2), 100);

        Outcome out = g.tick(at(2));

        assertThat(out.events()).containsExactly(new Event.TradeCancelled(p(1), p(2)));
        assertThat(g.trade()).isEmpty();
        assertThat(g.phase()).isEqualTo(Phase.AWAITING_ROLL);
    }

    /** If the offerer is short when the answer comes, accepting cancels the trade instead of refusing with a reason. */
    @Test
    void acceptingAnUnfundedOfferCancelsIt() {
        Game g = twoOwners();
        g.apply(p(1), new Command.ProposeTrade(p(2), STRASBURG_FOR_LITITZ), T0);
        Terms samPays300 = new Terms(Set.of(9), Set.of(), 0, 300, List.of(), List.of());
        g.apply(p(2), new Command.CounterTrade(samPays300), at(1));
        g.testSetCash(p(2), 100);

        assertThat(g.legalActions(p(1), at(2)).canAcceptTrade()).isTrue();   // depends on Dean's cash only
        Outcome out = g.apply(p(1), new Command.AcceptTrade(), at(2));

        assertThat(out.events()).containsExactly(new Event.TradeCancelled(p(1), p(2)));
        assertThat(g.deed(9).orElseThrow().owner()).isEqualTo(p(1));
        assertThat(g.player(p(1)).cash()).isEqualTo(1500);
        assertThat(g.player(p(2)).cash()).isEqualTo(100);
    }

    /** The one being asked may be short (spec §5.4): only their own Accept is blocked, and the offer stays open. */
    @Test
    void answererShortKeepsTheOfferOpen() {
        Game g = twoOwners();
        Terms ask = new Terms(Set.of(9), Set.of(), 0, 1600, List.of(), List.of());
        g.apply(p(1), new Command.ProposeTrade(p(2), ask), T0);
        assertThat(g.tick(at(1)).events()).isEmpty();
        assertThat(g.trade()).isPresent();
        assertThat(g.legalActions(p(2), at(1)).canAcceptTrade()).isFalse();
    }
}
