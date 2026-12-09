package com.landlord.rules;

/**
 * Rent the owner may still call, until the next dice roll (spec §6.2). {@code amount} is fixed when the
 * pawn lands, so building or trading before calling can't raise it.
 */
public record RentWindow(PlayerId owner, PlayerId lander, int space, int diceTotal, int amount) {
}
