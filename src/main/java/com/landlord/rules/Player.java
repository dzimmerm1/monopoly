package com.landlord.rules;

import java.util.ArrayList;
import java.util.List;

/** A seat in the game. Mutable, but only {@link Game} changes it. */
public final class Player {

    private final PlayerId id;
    private final String nickname;
    private final Pawn pawn;
    private int cash;
    private int position;
    private boolean inJail;
    private int jailTries;
    private final List<DeckType> jailCards = new ArrayList<>();
    private PlayerStatus status = PlayerStatus.ACTIVE;
    private int consecutiveForfeits;

    Player(PlayerId id, String nickname, Pawn pawn, int cash) {
        this.id = id;
        this.nickname = nickname;
        this.pawn = pawn;
        this.cash = cash;
    }

    public PlayerId id() { return id; }

    public String nickname() { return nickname; }

    public Pawn pawn() { return pawn; }

    public int cash() { return cash; }

    public int position() { return position; }

    public boolean inJail() { return inJail; }

    public int jailTries() { return jailTries; }

    public List<DeckType> jailCards() { return List.copyOf(jailCards); }

    public PlayerStatus status() { return status; }

    public int consecutiveForfeits() { return consecutiveForfeits; }

    public boolean isActive() { return status == PlayerStatus.ACTIVE; }

    void addCash(int amount) { cash += amount; }

    void setCash(int amount) { cash = amount; }

    void setPosition(int p) { position = p; }

    void setInJail(boolean j) {
        inJail = j;
        jailTries = 0;
    }

    void addJailTry() { jailTries++; }

    List<DeckType> jailCardsMutable() { return jailCards; }

    void setStatus(PlayerStatus s) { status = s; }

    void setConsecutiveForfeits(int n) { consecutiveForfeits = n; }
}
