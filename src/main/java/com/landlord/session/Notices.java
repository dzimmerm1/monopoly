package com.landlord.session;

import com.landlord.rules.Board;
import com.landlord.rules.ColorGroup;
import com.landlord.rules.DeckType;
import com.landlord.rules.Event;
import com.landlord.rules.PlayerId;
import com.landlord.rules.Space;
import com.landlord.rules.SpaceType;
import com.landlord.rules.Terms;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Turns rules events into the public notice every phone shows. Pure functions. A notice never
 * mentions a player's remaining balance (spec §4.4); only amounts that belong to the event itself.
 */
public final class Notices {

    private Notices() {
    }

    /** The notices for a run of events, in order. Moved only reads as a notice right after a card. */
    public static List<String> texts(List<Event> events, Board board, Function<PlayerId, String> name) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            if (e instanceof Event.Moved m) {
                boolean afterCard = i > 0 && events.get(i - 1) instanceof Event.CardDrawn;
                boolean intoJail = i + 1 < events.size() && events.get(i + 1) instanceof Event.WentToJail;
                if (afterCard && !intoJail) {
                    out.add(name.apply(m.player()) + " moved to " + board.space(m.to()).name() + ".");
                }
            } else {
                text(e, board, name).ifPresent(out::add);
            }
        }
        return out;
    }

    /** The notice for one event on its own. Moved has none here; use {@link #texts} for that. */
    public static Optional<String> text(Event e, Board board, Function<PlayerId, String> name) {
        return switch (e) {
            case Event.DiceRolled d -> Optional.of(name.apply(d.player()) + " rolled a " + (d.d1() + d.d2()) + "."
                    + (d.d1() == d.d2() ? " Doubles!" : ""));
            case Event.Moved m -> Optional.empty();
            case Event.Bought b -> Optional.of(name.apply(b.player()) + " bought " + board.space(b.space()).name() + ".");
            case Event.Passed p -> Optional.of(name.apply(p.player()) + " passed on " + board.space(p.space()).name() + ".");
            case Event.RentCalled r -> Optional.of(name.apply(r.owner()) + " called rent.");
            case Event.DebtPaid d -> Optional.of(debtPaid(d, board, name));
            case Event.Built b -> Optional.of(name.apply(b.player()) + " built " + buildings(b.houses(), b.hotels())
                    + " on the " + groupName(b.group()) + ".");
            case Event.BuildingsSold b -> Optional.of(name.apply(b.player()) + " sold "
                    + buildings(b.houses(), b.hotels()) + " on the " + groupName(b.group()) + ".");
            case Event.Mortgaged m -> Optional.of(name.apply(m.player()) + " mortgaged " + board.space(m.space()).name() + ".");
            case Event.MortgagePaidOff m -> Optional.of(name.apply(m.player()) + " paid off the mortgage on "
                    + board.space(m.space()).name() + ".");
            case Event.CardDrawn c -> Optional.of(name.apply(c.player()) + " drew " + deckName(c.deck())
                    + ": \"" + c.text() + "\"");
            case Event.TaxPaid t -> Optional.of(name.apply(t.player()) + " paid $" + t.amount() + " " + taxName(t.amount(), board) + ".");
            case Event.WentToJail j -> Optional.of(name.apply(j.player()) + " went to jail.");
            case Event.LeftJail j -> Optional.of(name.apply(j.player()) + " got out of jail.");
            case Event.JailCardUsed j -> Optional.of(name.apply(j.player()) + " used a Get out of jail free card.");
            case Event.TradeOpened t -> Optional.of(name.apply(t.trader()) + " and " + name.apply(t.partner()) + " are trading.");
            case Event.TradeDeclined t -> Optional.of(t.timedOut()
                    ? "The trade offer to " + name.apply(t.by()) + " expired."
                    : name.apply(t.by()) + " declined the trade.");
            case Event.TradeCancelled t -> Optional.of("The trade between " + name.apply(t.trader()) + " and "
                    + name.apply(t.partner()) + " was cancelled.");
            case Event.TradeCompleted t -> Optional.of(name.apply(t.trader()) + " traded "
                    + side(t.terms().giveSpaces(), t.terms().giveCash(), t.terms().giveJailCards(), board)
                    + " to " + name.apply(t.partner()) + " for "
                    + side(t.terms().getSpaces(), t.terms().getCash(), t.terms().getJailCards(), board) + ".");
            case Event.TurnStarted t -> Optional.of(name.apply(t.player()) + "'s turn.");
            case Event.TurnForfeited t -> Optional.of(name.apply(t.player()) + "'s turn was forfeited.");
            case Event.TurnSkipped t -> Optional.of("The host skipped " + name.apply(t.player()) + "'s turn.");
            case Event.PlayerRemoved p -> Optional.of(name.apply(p.player()) + " was removed from the game.");
            case Event.HostChanged h -> Optional.of(name.apply(h.host()) + " is now the host.");
            case Event.GamePaused p -> Optional.of("The host paused the game.");
            case Event.GameResumed r -> Optional.of("The host resumed the game.");
            case Event.Bankrupt b -> Optional.of(name.apply(b.debtor()) + " went bankrupt to "
                    + (b.creditor() == null ? "the bank" : name.apply(b.creditor())) + ".");
            case Event.GameOver g -> Optional.of(g.results().isEmpty() ? "Game over."
                    : "Game over. " + name.apply(g.results().get(0).player()) + " wins!");
            case Event.TurnEnded t -> Optional.empty();
            case Event.MortgageTransferFee f -> Optional.empty();
            case Event.TradeCountered c -> Optional.empty();
        };
    }

    private static String debtPaid(Event.DebtPaid d, Board board, Function<PlayerId, String> name) {
        String debtor = name.apply(d.debtor());
        if (!d.automatic()) {
            return debtor + " paid $" + d.amount() + ".";
        }
        String raised = d.raisedBy().isEmpty() ? "" : " (" + String.join(", ", d.raisedBy()) + ")";
        if (d.creditor() == null) {
            return debtor + " didn't respond. $" + d.amount() + " was paid automatically to the bank" + raised + ".";
        }
        return debtor + " didn't respond. $" + d.amount() + " rent was paid automatically to "
                + name.apply(d.creditor()) + raised + ".";
    }

    private static String buildings(int houses, int hotels) {
        String h = houses == 1 ? "1 house" : houses + " houses";
        String t = hotels == 1 ? "a hotel" : hotels + " hotels";
        if (houses > 0 && hotels > 0) {
            return h + " and " + t;
        }
        return hotels > 0 ? t : h;
    }

    private static String groupName(ColorGroup group) {
        return group.name().toLowerCase(Locale.ROOT).replace('_', ' ') + " group";
    }

    private static String deckName(DeckType deck) {
        return deck == DeckType.MARKET_DAY ? "Market Day" : "Town Hall";
    }

    /** TaxPaid carries only the amount; the board's tax spaces have different amounts. */
    private static String taxName(int amount, Board board) {
        return board.spaces().stream()
                .filter(s -> s.type() == SpaceType.TAX && s.tax() == amount)
                .map(Space::name).findFirst().orElse("tax");
    }

    private static String side(java.util.Set<Integer> spaces, int cash, List<DeckType> jailCards, Board board) {
        List<String> parts = new ArrayList<>();
        spaces.stream().sorted().forEach(i -> parts.add(board.space(i).name()));
        if (cash > 0) {
            parts.add("$" + cash);
        }
        jailCards.forEach(c -> parts.add("a Get out of jail free card"));
        return switch (parts.size()) {
            case 0 -> "nothing";
            case 1 -> parts.get(0);
            default -> String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
        };
    }
}
