package com.landlord.rules;

/** The fixed numbers of the game (spec §5–§7). */
public final class Rules {
    public static final int START_CASH = 1500;
    public static final int PASS_START = 200;
    public static final int JAIL_FINE = 50;
    public static final int BANK_HOUSES = 32;
    public static final int BANK_HOTELS = 12;
    public static final int HOTEL = 5;
    public static final int MAX_JAIL_TRIES = 3;
    public static final int TURN_SECONDS = 30;
    public static final int DEBT_SECONDS = 30;
    public static final int TRADE_SECONDS = 30;
    public static final int DECISION_SECONDS = 30;
    public static final int ROLL_COUNTDOWN_SECONDS = 5;
    public static final int ANIMATION_ALLOWANCE_SECONDS = 3;
    public static final int FORFEITS_TO_REMOVE = 2;

    private Rules() {
    }
}
