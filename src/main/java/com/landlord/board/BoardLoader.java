package com.landlord.board;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.landlord.rules.Board;
import com.landlord.rules.Card;
import com.landlord.rules.CardAction;
import com.landlord.rules.ColorGroup;
import com.landlord.rules.DeckType;
import com.landlord.rules.Space;
import com.landlord.rules.SpaceType;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Loads and checks the board and card data from the classpath (spec §9.6). */
public final class BoardLoader {

    private static final ObjectMapper JSON = new ObjectMapper();

    private BoardLoader() {
    }

    record BoardFile(List<Space> spaces) {
    }

    public static Board loadBoard(String classpathResource) {
        BoardFile file = read(classpathResource, BoardFile.class);
        Board board = new Board(file.spaces() == null ? List.of() : file.spaces());
        check(board);
        return board;
    }

    static void check(Board board) {
        List<Space> spaces = board.spaces();
        if (spaces.size() != Board.SIZE) {
            throw new IllegalStateException("board must have 40 spaces, found " + spaces.size());
        }
        for (int i = 0; i < spaces.size(); i++) {
            Space s = spaces.get(i);
            if (s.index() != i) {
                throw new IllegalStateException("space " + i + " has index " + s.index());
            }
            if (s.type() == SpaceType.STREET && (s.group() == null || s.rents().size() != 6 || s.houseCost() <= 0)) {
                throw new IllegalStateException("street " + s.name() + " needs a group, 6 rents and a house cost");
            }
            if (s.type() == SpaceType.ROUTE && s.rents().size() != 4) {
                throw new IllegalStateException("route " + s.name() + " needs 4 rents");
            }
        }
        for (ColorGroup g : ColorGroup.values()) {
            int expected = (g == ColorGroup.BROWN || g == ColorGroup.DARK_BLUE) ? 2 : 3;
            if (board.group(g).size() != expected) {
                throw new IllegalStateException("group " + g + " must have " + expected + " streets");
            }
        }
    }

    record CardFile(List<CardEntry> cards) {
    }

    record CardEntry(DeckType deck, int number, String text, ActionEntry action) {
    }

    record ActionEntry(String type, String target, Integer steps, SpaceType spaceType, Integer amount,
                       Integer perHouse, Integer perHotel) {
    }

    /** Loads both decks, in file order, resolving move targets by space name. */
    public static Map<DeckType, List<Card>> loadCards(String classpathResource, Board board) {
        CardFile file = read(classpathResource, CardFile.class);
        Map<DeckType, List<Card>> decks = new EnumMap<>(DeckType.class);
        for (DeckType d : DeckType.values()) {
            decks.put(d, new ArrayList<>());
        }
        for (CardEntry e : file.cards()) {
            decks.get(e.deck()).add(new Card(e.deck(), e.number(), e.text(), toAction(e, board)));
        }
        decks.replaceAll((d, cards) -> List.copyOf(cards));
        return decks;
    }

    private static CardAction toAction(CardEntry e, Board board) {
        ActionEntry a = e.action();
        return switch (a.type()) {
            case "MOVE_TO" -> new CardAction.MoveTo(resolve(a.target(), board, e));
            case "MOVE_BY" -> new CardAction.MoveBy(a.steps());
            case "MOVE_TO_NEAREST" -> new CardAction.MoveToNearest(a.spaceType());
            case "COLLECT" -> new CardAction.Collect(a.amount());
            case "PAY" -> new CardAction.Pay(a.amount());
            case "PAY_EACH_PLAYER" -> new CardAction.PayEachPlayer(a.amount());
            case "COLLECT_FROM_EACH_PLAYER" -> new CardAction.CollectFromEachPlayer(a.amount());
            case "REPAIRS" -> new CardAction.Repairs(a.perHouse(), a.perHotel());
            case "GO_TO_JAIL" -> new CardAction.GoToJail();
            case "JAIL_FREE" -> new CardAction.JailFree();
            default -> throw new IllegalStateException("card " + e.deck() + " #" + e.number()
                    + " has unknown action " + a.type());
        };
    }

    private static int resolve(String target, Board board, CardEntry e) {
        try {
            return board.indexOf(target);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("card " + e.deck() + " #" + e.number()
                    + " moves to unknown space " + target, ex);
        }
    }

    static <T> T read(String resource, Class<T> type) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing resource " + resource);
            }
            return JSON.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
