package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static com.landlord.rules.GameFixture.T0;
import static com.landlord.rules.GameFixture.at;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegalActionsTest {

    /**
     * The property every case checks: each action reported legal is accepted by {@code apply} on a fresh
     * copy of the game, and each simple action reported illegal is rejected.
     */
    private static LegalActions check(Supplier<Game> setup, PlayerId who, Instant now) {
        LegalActions la = setup.get().legalActions(who, now);
        Instant when = la.rollAllowedAt().filter(now::isBefore).orElse(now);
        for (Command c : legalCommands(la, setup.get(), who)) {
            Instant t = c instanceof Command.Roll ? when : now;
            assertThatCode(() -> setup.get().apply(who, c, t)).as("legal %s", c).doesNotThrowAnyException();
        }
        Map<Command, Boolean> simple = Map.ofEntries(
                Map.entry(new Command.Roll(), la.canRoll()),
                Map.entry(new Command.EndTurn(), la.canEndTurn()),
                Map.entry(new Command.Buy(), la.canBuy() && la.buyAffordable()),
                Map.entry(new Command.Pass(), la.canPass()),
                Map.entry(new Command.CallRent(), la.canCallRent()),
                Map.entry(new Command.PayDebt(), la.canPayDebt()),
                Map.entry(new Command.AcceptTrade(), la.canAcceptTrade()),
                Map.entry(new Command.DeclineTrade(), la.canAnswerTrade()),
                Map.entry(new Command.PayJailFine(), la.canPayJailFine()),
                Map.entry(new Command.UseJailCard(), la.canUseJailCard()),
                Map.entry(new Command.SkipTurn(), la.canSkipTurn()),
                Map.entry(new Command.EndGameEarly(), la.canEndGame()));
        simple.forEach((c, legal) -> {
            if (!legal) {
                Instant t = c instanceof Command.Roll ? when : now;
                assertThatThrownBy(() -> setup.get().apply(who, c, t)).as("illegal %s", c)
                        .isInstanceOf(RejectedException.class);
            }
        });
        return la;
    }

    private static List<Command> legalCommands(LegalActions la, Game g, PlayerId who) {
        List<Command> cs = new ArrayList<>();
        if (la.canRoll()) cs.add(new Command.Roll());
        if (la.canEndTurn()) cs.add(new Command.EndTurn());
        if (la.canBuy() && la.buyAffordable()) cs.add(new Command.Buy());
        if (la.canPass()) cs.add(new Command.Pass());
        if (la.canCallRent()) cs.add(new Command.CallRent());
        if (la.canPayDebt()) cs.add(new Command.PayDebt());
        if (la.canAcceptTrade()) cs.add(new Command.AcceptTrade());
        if (la.canAnswerTrade()) cs.add(new Command.DeclineTrade());
        if (la.canPayJailFine()) cs.add(new Command.PayJailFine());
        if (la.canUseJailCard()) cs.add(new Command.UseJailCard());
        if (la.canSkipTurn()) cs.add(new Command.SkipTurn());
        if (la.canEndGame()) cs.add(new Command.EndGameEarly());
        la.buildable().forEach(s -> cs.add(new Command.Build(Map.of(s, 1))));
        la.sellable().forEach(s -> cs.add(new Command.SellBuilding(s)));
        la.mortgageable().forEach(s -> cs.add(new Command.Mortgage(s)));
        la.payOffable().forEach(s -> cs.add(new Command.PayOffMortgage(s)));
        la.pendingMortgageDecisions().forEach(s -> cs.add(new Command.DecideTransferredMortgage(s, false)));
        la.removable().forEach(r -> cs.add(new Command.RemovePlayer(r)));
        if (la.canTrade() && g.player(who).cash() >= 1) {
            la.tradePartners().forEach(partner ->
                    cs.add(new Command.ProposeTrade(partner, new Terms(Set.of(), Set.of(), 1, 0, List.of(), List.of()))));
        }
        return cs;
    }

    @Test
    void rollAgainAfterDoubles() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2, 2, 2, 1, 2);
            g.apply(p(1), new Command.Roll(), T0);                 // 0 -> 4 County Tax, paid
            return g;
        };
        LegalActions la = check(setup, p(1), at(1));
        assertThat(la.canRoll()).isTrue();
        assertThat(la.rollIsRollAgain()).isTrue();
        assertThat(la.canEndTurn()).isFalse();
        LegalActions other = check(setup, p(2), at(1));
        assertThat(other.canRoll()).isFalse();
    }

    @Test
    void callRentOnlyForOwnerDuringWindow() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(3, 4, 5);
            g.testGiveDeed(9, p(2), 0, false);
            g.apply(p(1), new Command.Roll(), T0);
            return g;
        };
        assertThat(check(setup, p(2), at(1)).canCallRent()).isTrue();
        assertThat(check(setup, p(3), at(1)).canCallRent()).isFalse();
        LegalActions lander = check(setup, p(1), at(1));
        assertThat(lander.canCallRent()).isFalse();
        assertThat(lander.canEndTurn()).isTrue();
    }

    @Test
    void rollCountdownShown() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(3, 4, 5, 1, 2);
            g.testGiveDeed(9, p(2), 0, false);
            g.apply(p(1), new Command.Roll(), T0);
            g.apply(p(1), new Command.EndTurn(), at(1));
            return g;
        };
        LegalActions la = check(setup, p(2), at(2));
        assertThat(la.canRoll()).isTrue();
        assertThat(la.rollAllowedAt()).contains(at(10));
    }

    @Test
    void buyNotAffordableShown() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2, 4, 5);
            g.testSetCash(p(1), 100);
            g.apply(p(1), new Command.Roll(), T0);                 // 0 -> 9 Strasburg 120
            return g;
        };
        LegalActions la = check(setup, p(1), at(1));
        assertThat(la.canBuy()).isTrue();
        assertThat(la.buyAffordable()).isFalse();
        assertThat(la.canPass()).isTrue();
    }

    @Test
    void payOffOnlyWhenAffordable() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2, 1, 2);
            g.testGiveDeed(9, p(1), 0, true);                      // payoff 66
            g.testGiveDeed(37, p(1), 0, true);                     // payoff 187
            g.testSetCash(p(1), 100);
            return g;
        };
        LegalActions la = check(setup, p(1), T0);
        assertThat(la.payOffable()).containsExactly(9);
        assertThat(check(setup, p(2), T0).payOffable()).isEmpty();
    }

    @Test
    void buildableFollowsEvenRule() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2, 1, 2);
            g.testGiveDeed(6, p(1), 1, false);
            g.testGiveDeed(8, p(1), 1, false);
            g.testGiveDeed(9, p(1), 0, false);
            g.testSetBankHouses(30);
            return g;
        };
        LegalActions la = check(setup, p(1), T0);
        assertThat(la.buildable()).containsExactly(9);
        assertThat(la.sellable()).containsExactlyInAnyOrder(6, 8);
        assertThat(la.mortgageable()).isEmpty();
    }

    @Test
    void spectatorHasNoActions() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(3);
            g.testGiveDeed(9, p(2), 0, false);
            g.testSetCash(p(1), 0);
            g.testOpenDebt(p(1), null, 100, T0);
            g.tick(at(31));                                        // p1, the host, goes bankrupt
            return g;
        };
        Game g = setup.get();
        assertThat(g.player(p(1)).status()).isEqualTo(PlayerStatus.BANKRUPT);
        assertThat(g.host()).isEqualTo(p(2));
        LegalActions la = check(setup, p(1), at(32));
        assertThat(la).isEqualTo(LegalActions.none(g.turnDeadline()));
    }

    @Test
    void hostSeesSettings() {
        Supplier<Game> setup = () -> GameFixture.game(3, 1, 2);
        LegalActions host = check(setup, p(1), T0);
        assertThat(host.isHost()).isTrue();
        assertThat(host.canSkipTurn()).isTrue();
        assertThat(host.canEndGame()).isTrue();
        assertThat(host.removable()).containsExactlyInAnyOrder(p(2), p(3));
        LegalActions guest = check(setup, p(2), T0);
        assertThat(guest.isHost()).isFalse();
        assertThat(guest.removable()).isEmpty();
    }

    @Test
    void canAcceptTradeFalseWhenShortButTraderNotTold() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2);
            g.testGiveDeed(9, p(1), 0, false);
            g.apply(p(1), new Command.ProposeTrade(p(2), new Terms(Set.of(9), Set.of(), 0, 200, List.of(), List.of())), T0);
            g.testSetCash(p(2), 150);
            return g;
        };
        LegalActions partner = check(setup, p(2), at(1));
        assertThat(partner.canAnswerTrade()).isTrue();
        assertThat(partner.canAcceptTrade()).isFalse();
        LegalActions trader = check(setup, p(1), at(1));
        assertThat(trader.canAnswerTrade()).isFalse();
        assertThat(trader.canAcceptTrade()).isFalse();
        assertThat(trader.canTrade()).isFalse();
    }

    @Test
    void answeringPartnerSeesTradeableSpacesForACounter() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2);
            g.testGiveDeed(9, p(1), 0, false);
            g.testGiveDeed(5, p(2), 0, false);
            g.testGiveDeed(1, p(2), 1, false);
            g.testGiveDeed(3, p(2), 0, false);
            g.apply(p(1), new Command.ProposeTrade(p(2), new Terms(Set.of(9), Set.of(), 0, 0, List.of(), List.of())), T0);
            return g;
        };
        LegalActions partner = check(setup, p(2), at(1));
        assertThat(partner.canAnswerTrade()).isTrue();
        assertThat(partner.canTrade()).isFalse();
        assertThat(partner.tradePartners()).isEmpty();
        assertThat(partner.tradeableSpaces()).containsExactlyInAnyOrder(5, 9);
        LegalActions trader = check(setup, p(1), at(1));
        assertThat(trader.tradeableSpaces()).isEmpty();
    }

    @Test
    void debtorSeesPayAndManageOffTurn() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(3, 4, 5);
            g.testGiveDeed(9, p(3), 0, false);
            g.testGiveDeed(1, p(1), 0, false);
            g.apply(p(1), new Command.Roll(), T0);
            g.apply(p(1), new Command.EndTurn(), at(1));
            g.apply(p(3), new Command.CallRent(), at(2));
            return g;
        };
        LegalActions la = check(setup, p(1), at(3));
        assertThat(la.canPayDebt()).isTrue();
        assertThat(la.mortgageable()).containsExactly(1);
        assertThat(la.canTrade()).isFalse();
        assertThat(la.debtDeadline()).contains(at(32));
        assertThat(check(setup, p(2), at(3)).canRoll()).isFalse();
    }

    @Test
    void jailOptions() {
        Supplier<Game> setup = () -> {
            Game g = GameFixture.game(2, 1, 2);
            g.testJail(p(1));
            g.testGiveJailCard(p(1), DeckType.MARKET_DAY);
            return g;
        };
        LegalActions la = check(setup, p(1), T0);
        assertThat(la.canPayJailFine()).isTrue();
        assertThat(la.canUseJailCard()).isTrue();
        assertThat(la.canRoll()).isTrue();
    }
}
