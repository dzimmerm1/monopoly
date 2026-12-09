package com.landlord.rules;

/** One line of the final results: a player and what everything they hold is worth in cash (spec §7.1). */
public record Result(PlayerId player, int liquidationValue) {
}
