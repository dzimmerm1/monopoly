package com.landlord.rules;

import java.time.Instant;

/**
 * Money a player owes and hasn't paid yet. {@code creditor} is null when it's owed to the bank.
 * After {@code deadline} the game pays it automatically (spec §6.2, §6.7).
 */
public record Debt(PlayerId debtor, PlayerId creditor, int amount, String reason, Instant deadline) {

    public Debt withDeadline(Instant newDeadline) {
        return new Debt(debtor, creditor, amount, reason, newDeadline);
    }

    public Debt withCreditor(PlayerId newCreditor) {
        return new Debt(debtor, newCreditor, amount, reason, deadline);
    }
}
