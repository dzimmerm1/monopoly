package com.landlord.session;

import com.landlord.rules.Pawn;
import com.landlord.rules.PlayerId;

/** A player's place in a session, with the secret token that proves it. */
public record Seat(PlayerId id, String nickname, Pawn pawn, String token) {
}
