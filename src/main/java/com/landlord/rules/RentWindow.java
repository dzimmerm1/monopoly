package com.landlord.rules;

/** Rent the owner may still call, until the next dice roll (spec §6.2). */
public record RentWindow(PlayerId owner, PlayerId lander, int space, int diceTotal) {
}
