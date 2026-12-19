package com.landlord.session;

import com.landlord.board.BoardLoader;
import com.landlord.rules.Board;
import com.landlord.rules.Card;
import com.landlord.rules.ColorGroup;
import com.landlord.rules.Command;
import com.landlord.rules.DeckType;
import com.landlord.rules.Event;
import com.landlord.rules.Game;
import com.landlord.rules.IdentityShuffler;
import com.landlord.rules.Pawn;
import com.landlord.rules.Phase;
import com.landlord.rules.PlayerId;
import com.landlord.rules.RejectedException;
import com.landlord.rules.Result;
import com.landlord.rules.RulesTestAccess;
import com.landlord.rules.ScriptedDice;
import com.landlord.rules.Terms;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class NoticesTest {

    private static final Board BOARD = BoardLoader.loadBoard("boards/lancaster.json");
    private static final Map<DeckType, List<Card>> DECKS = BoardLoader.loadCards("boards/lancaster-cards.json", BOARD);
    private static final PlayerId DEAN = new PlayerId("p1");
    private static final PlayerId SAM = new PlayerId("p2");
    private static final PlayerId ANN = new PlayerId("p3");
    private static final Function<PlayerId, String> NAMES =
            id -> id.equals(DEAN) ? "Dean" : id.equals(SAM) ? "Sam" : "Ann";
    private static final int STRASBURG = 9;
    private static final int LITITZ = BOARD.indexOf("Lititz");

    private static String text(Event e) {
        return Notices.text(e, BOARD, NAMES).orElseThrow();
    }

    private static void assertNoNotice(Event e) {
        assertThat(Notices.text(e, BOARD, NAMES)).isEmpty();
    }

    @Test
    void pausedAndResumed() {
        assertThat(text(new Event.GamePaused(DEAN))).isEqualTo("The host paused the game.");
        assertThat(text(new Event.GameResumed(DEAN))).isEqualTo("The host resumed the game.");
    }

    @Test
    void diceRolled() {
        assertThat(text(new Event.DiceRolled(DEAN, 3, 4))).isEqualTo("Dean rolled a 7.");
        assertThat(text(new Event.DiceRolled(DEAN, 3, 3))).isEqualTo("Dean rolled a 6. Doubles!");
    }

    @Test
    void movedOnlyReadsAfterACard() {
        Event moved = new Event.Moved(DEAN, 7, STRASBURG, false);
        assertNoNotice(moved);
        assertThat(Notices.texts(List.of(new Event.DiceRolled(DEAN, 3, 4), new Event.Moved(DEAN, 0, 7, false)),
                BOARD, NAMES)).containsExactly("Dean rolled a 7.");
        assertThat(Notices.texts(List.of(new Event.CardDrawn(DEAN, DeckType.MARKET_DAY, 2, "Go ahead."), moved),
                BOARD, NAMES)).containsExactly("Dean drew Market Day: \"Go ahead.\"", "Dean moved to Strasburg.");
    }

    @Test
    void cardIntoJailDoesNotSayMoved() {
        assertThat(Notices.texts(List.of(
                new Event.CardDrawn(DEAN, DeckType.TOWN_HALL, 3, "Go to jail."),
                new Event.Moved(DEAN, 2, Board.JAIL, false),
                new Event.WentToJail(DEAN)), BOARD, NAMES))
                .containsExactly("Dean drew Town Hall: \"Go to jail.\"", "Dean went to jail.");
    }

    @Test
    void boughtAndPassed() {
        assertThat(text(new Event.Bought(DEAN, STRASBURG, 120))).isEqualTo("Dean bought Strasburg.");
        assertThat(text(new Event.Passed(DEAN, STRASBURG))).isEqualTo("Dean passed on Strasburg.");
    }

    @Test
    void rentCalledAndManualPayment() {
        assertThat(text(new Event.RentCalled(SAM, DEAN, STRASBURG, 35))).isEqualTo("Sam called rent.");
        assertThat(text(new Event.DebtPaid(DEAN, SAM, 35, false, List.of()))).isEqualTo("Dean paid $35.");
    }

    @Test
    void automaticPayment() {
        assertThat(text(new Event.DebtPaid(DEAN, SAM, 35, true, List.of("sold 1 house", "mortgaged Strasburg"))))
                .isEqualTo("Dean didn't respond. $35 rent was paid automatically to Sam (sold 1 house, mortgaged Strasburg).");
        assertThat(text(new Event.DebtPaid(DEAN, SAM, 35, true, List.of())))
                .isEqualTo("Dean didn't respond. $35 rent was paid automatically to Sam.");
        assertThat(text(new Event.DebtPaid(DEAN, null, 35, true, List.of())))
                .isEqualTo("Dean didn't respond. $35 was paid automatically to the bank.");
        assertThat(text(new Event.DebtPaid(DEAN, null, 35, true, List.of("sold 2 houses"))))
                .isEqualTo("Dean didn't respond. $35 was paid automatically to the bank (sold 2 houses).");
    }

    @Test
    void built() {
        assertThat(text(new Event.Built(DEAN, ColorGroup.ORANGE, 3, 0, 150))).isEqualTo("Dean built 3 houses on the orange group.");
        assertThat(text(new Event.Built(DEAN, ColorGroup.ORANGE, 1, 0, 50))).isEqualTo("Dean built 1 house on the orange group.");
        assertThat(text(new Event.Built(DEAN, ColorGroup.DARK_BLUE, 0, 1, 50))).isEqualTo("Dean built a hotel on the dark blue group.");
        assertThat(text(new Event.Built(DEAN, ColorGroup.LIGHT_BLUE, 0, 2, 50))).isEqualTo("Dean built 2 hotels on the light blue group.");
        assertThat(text(new Event.Built(DEAN, ColorGroup.ORANGE, 3, 1, 50))).isEqualTo("Dean built 3 houses and a hotel on the orange group.");
    }

    @Test
    void buildingsSold() {
        assertThat(text(new Event.BuildingsSold(DEAN, ColorGroup.ORANGE, 2, 0, 100))).isEqualTo("Dean sold 2 houses on the orange group.");
        assertThat(text(new Event.BuildingsSold(DEAN, ColorGroup.ORANGE, 0, 1, 100))).isEqualTo("Dean sold a hotel on the orange group.");
    }

    @Test
    void mortgages() {
        assertThat(text(new Event.Mortgaged(DEAN, STRASBURG, 60))).isEqualTo("Dean mortgaged Strasburg.");
        assertThat(text(new Event.MortgagePaidOff(DEAN, STRASBURG, 66))).isEqualTo("Dean paid off the mortgage on Strasburg.");
    }

    @Test
    void cardDrawn() {
        assertThat(text(new Event.CardDrawn(DEAN, DeckType.MARKET_DAY, 1, "Advance to Start.")))
                .isEqualTo("Dean drew Market Day: \"Advance to Start.\"");
        assertThat(text(new Event.CardDrawn(DEAN, DeckType.TOWN_HALL, 1, "Pay up.")))
                .isEqualTo("Dean drew Town Hall: \"Pay up.\"");
    }

    @Test
    void taxPaid() {
        assertThat(text(new Event.TaxPaid(DEAN, 180))).isEqualTo("Dean paid $180 County Tax.");
        assertThat(text(new Event.TaxPaid(DEAN, 90))).isEqualTo("Dean paid $90 School Tax.");
    }

    @Test
    void jail() {
        assertThat(text(new Event.WentToJail(DEAN))).isEqualTo("Dean went to jail.");
        assertThat(text(new Event.LeftJail(DEAN, "paid"))).isEqualTo("Dean got out of jail.");
        assertThat(text(new Event.JailCardUsed(DEAN, DeckType.MARKET_DAY))).isEqualTo("Dean used a Get out of jail free card.");
    }

    @Test
    void tradeLifecycle() {
        assertThat(text(new Event.TradeOpened(DEAN, SAM))).isEqualTo("Dean and Sam are trading.");
        assertThat(text(new Event.TradeDeclined(SAM, false))).isEqualTo("Sam declined the trade.");
        assertThat(text(new Event.TradeDeclined(SAM, true))).isEqualTo("The trade offer to Sam expired.");
        assertThat(text(new Event.TradeCancelled(DEAN, SAM))).isEqualTo("The trade between Dean and Sam was cancelled.");
        assertNoNotice(new Event.TradeCountered(SAM));
    }

    @Test
    void tradeCompleted() {
        Terms terms = new Terms(Set.of(STRASBURG), Set.of(LITITZ), 200, 0, List.of(), List.of());
        assertThat(text(new Event.TradeCompleted(DEAN, SAM, terms)))
                .isEqualTo("Dean traded Strasburg and $200 to Sam for Lititz.");
        Terms jailCard = new Terms(Set.of(), Set.of(), 0, 0, List.of(DeckType.TOWN_HALL), List.of());
        assertThat(text(new Event.TradeCompleted(DEAN, SAM, jailCard)))
                .isEqualTo("Dean traded a Get out of jail free card to Sam for nothing.");
        Terms three = new Terms(Set.of(STRASBURG), Set.of(), 150, 0, List.of(DeckType.MARKET_DAY), List.of());
        assertThat(text(new Event.TradeCompleted(DEAN, SAM, three)))
                .isEqualTo("Dean traded Strasburg, $150 and a Get out of jail free card to Sam for nothing.");
    }

    @Test
    void turnNotices() {
        assertThat(text(new Event.TurnStarted(DEAN))).isEqualTo("Dean's turn.");
        assertThat(text(new Event.TurnForfeited(DEAN))).isEqualTo("Dean's turn was forfeited.");
        assertThat(text(new Event.TurnSkipped(DEAN))).isEqualTo("The host skipped Dean's turn.");
        assertNoNotice(new Event.TurnEnded(DEAN));
    }

    @Test
    void removedAndHost() {
        assertThat(text(new Event.PlayerRemoved(DEAN))).isEqualTo("Dean was removed from the game.");
        assertThat(text(new Event.HostChanged(SAM))).isEqualTo("Sam is now the host.");
    }

    @Test
    void bankrupt() {
        assertThat(text(new Event.Bankrupt(DEAN, SAM))).isEqualTo("Dean went bankrupt to Sam.");
        assertThat(text(new Event.Bankrupt(DEAN, null))).isEqualTo("Dean went bankrupt to the bank.");
    }

    @Test
    void gameOver() {
        assertThat(text(new Event.GameOver(List.of(new Result(SAM, 3000), new Result(DEAN, 100)))))
                .isEqualTo("Game over. Sam wins!");
    }

    @Test
    void mortgageTransferFeeNeedsNoNotice() {
        assertNoNotice(new Event.MortgageTransferFee(DEAN, STRASBURG, 6));
    }

    // ------------------------------------------------------------------ cash privacy

    @Test
    void noNoticeShowsABalance() {
        Instant now = Instant.parse("2026-01-01T12:00:00Z");
        Random random = new Random(7);
        ScriptedDice dice = new ScriptedDice();
        for (int i = 0; i < 400; i++) {
            dice.add(1 + random.nextInt(6));
        }
        Game game = Game.start(BOARD, DECKS, List.of(
                new Game.NewPlayer(DEAN, "Dean", Pawn.values()[0]),
                new Game.NewPlayer(SAM, "Sam", Pawn.values()[1]),
                new Game.NewPlayer(ANN, "Ann", Pawn.values()[2])), DEAN, dice, new IdentityShuffler(), now);
        RulesTestAccess.setCash(game, DEAN, 1237);
        RulesTestAccess.setCash(game, SAM, 1381);
        RulesTestAccess.setCash(game, ANN, 1453);

        List<String> notices = new ArrayList<>();
        int commands = 0;
        // Dean owns the brown group with a house on each, for build, sell and mortgage notices.
        RulesTestAccess.giveDeed(game, 1, DEAN, 0, false);
        RulesTestAccess.giveDeed(game, 3, DEAN, 0, false);
        commands += run(game, DEAN, new Command.Build(Map.of(1, 1, 3, 1)), now, notices);
        commands += run(game, DEAN, new Command.SellBuilding(3), now, notices);
        commands += run(game, DEAN, new Command.SellBuilding(1), now, notices);
        commands += run(game, DEAN, new Command.Mortgage(3), now, notices);
        commands += run(game, DEAN, new Command.PayOffMortgage(3), now, notices);
        // A trade that is declined, then one that completes.
        RulesTestAccess.giveDeed(game, STRASBURG, SAM, 0, false);
        commands += run(game, DEAN, new Command.ProposeTrade(SAM,
                new Terms(Set.of(), Set.of(STRASBURG), 110, 0, List.of(), List.of())), now, notices);
        commands += run(game, SAM, new Command.DeclineTrade(), now, notices);
        commands += run(game, DEAN, new Command.ProposeTrade(SAM,
                new Terms(Set.of(), Set.of(STRASBURG), 110, 0, List.of(), List.of())), now, notices);
        commands += run(game, SAM, new Command.AcceptTrade(), now, notices);

        assertThat(commands).as("setup commands all accepted").isEqualTo(9);

        // Then play on with dice until about 30 commands have run, calling rent half the time.
        int step = 0;
        while (commands < 60 && step < 400 && game.phase() != Phase.GAME_OVER) {
            now = now.plusSeconds(5);
            step++;
            PlayerId current = game.current().id();
            switch (game.phase()) {
                case AWAITING_ROLL -> commands += run(game, current, new Command.Roll(), now, notices);
                case AWAITING_BUY -> {
                    int done = step % 3 == 0 ? 0 : run(game, current, new Command.Buy(), now, notices);
                    commands += done > 0 ? done : run(game, current, new Command.Pass(), now, notices);
                }
                case AWAITING_END -> {
                    var window = game.rentWindow();
                    if (window.isPresent() && step % 2 == 0) {
                        commands += run(game, window.get().owner(), new Command.CallRent(), now, notices);
                    } else {
                        int ended = run(game, current, new Command.EndTurn(), now, notices);
                        commands += ended > 0 ? ended : run(game, current, new Command.Roll(), now, notices);
                    }
                }
                case DEBT_DUE -> commands += run(game, game.debt().orElseThrow().debtor(), new Command.PayDebt(), now, notices);
                default -> {
                    now = now.plusSeconds(60);
                    notices.addAll(Notices.texts(game.tick(now).events(), BOARD, NAMES));
                    commands++;
                }
            }
        }
        // An unanswered debt is paid automatically.
        RulesTestAccess.openDebt(game, SAM, ANN, 400, now);
        now = now.plusSeconds(120);
        notices.addAll(collectAndCheck(game, game.tick(now).events()));
        commands++;
        // Finish with an automatic payment that sells and mortgages, ending in bankruptcy.
        RulesTestAccess.openDebt(game, DEAN, SAM, 5000, now);
        now = now.plusSeconds(120);
        notices.addAll(collectAndCheck(game, game.tick(now).events()));
        commands++;

        assertThat(commands).isGreaterThanOrEqualTo(30);
        assertThat(notices).isNotEmpty().anyMatch(n -> n.contains("didn't respond"));
    }

    /** Applies the command, then checks the notices against every player's cash before and after. */
    private int run(Game game, PlayerId actor, Command command, Instant now, List<String> sink) {
        List<Integer> before = cashOf(game);
        List<Event> events;
        try {
            events = game.apply(actor, command, now).events();
        } catch (RejectedException e) {
            return 0;
        }
        List<String> texts = Notices.texts(events, BOARD, NAMES);
        for (String t : texts) {
            for (int cash : before) {
                assertThat(t).as("notice vs previous balance").doesNotContain("$" + cash);
            }
        }
        sink.addAll(collectAndCheck(game, events));
        return 1;
    }

    private List<String> collectAndCheck(Game game, List<Event> events) {
        List<String> texts = Notices.texts(events, BOARD, NAMES);
        for (String t : texts) {
            for (int cash : cashOf(game)) {
                assertThat(t).as("notice vs current balance").doesNotContain("$" + cash);
            }
        }
        return texts;
    }

    private static List<Integer> cashOf(Game game) {
        return game.players().stream().map(p -> p.cash()).toList();
    }
}
