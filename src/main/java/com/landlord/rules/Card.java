package com.landlord.rules;

/** One card: its deck, its number within the deck (1–16), its text and what it does. */
public record Card(DeckType deck, int number, String text, CardAction action) {
}
