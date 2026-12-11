package com.landlord.session;

import com.landlord.board.BoardLoader;
import com.landlord.rules.Board;
import com.landlord.rules.Card;
import com.landlord.rules.DeckType;
import com.landlord.rules.Dice;
import com.landlord.rules.RandomDice;
import com.landlord.rules.RandomShuffler;
import com.landlord.rules.Shuffler;
import jakarta.enterprise.context.ApplicationScoped;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/** Supplies the board, decks and randomness for new games. Tests override the random parts. */
@ApplicationScoped
public class GameFactory {

    private final SecureRandom secure = new SecureRandom();
    private volatile Board board;
    private volatile Map<DeckType, List<Card>> decks;

    public Board board() {
        load();
        return board;
    }

    public Map<DeckType, List<Card>> decks() {
        load();
        return decks;
    }

    public Dice dice() {
        return new RandomDice(secure);
    }

    public Shuffler shuffler() {
        return new RandomShuffler(secure);
    }

    public RandomGenerator random() {
        return secure;
    }

    private synchronized void load() {
        if (board == null) {
            Board b = BoardLoader.loadBoard("boards/lancaster.json");
            decks = BoardLoader.loadCards("boards/lancaster-cards.json", b);
            board = b;
        }
    }
}
