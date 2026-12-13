package com.landlord.session;

import com.landlord.rules.Pawn;
import com.landlord.rules.PlayerId;

/** What the lobby shows about a seat. Never the token. */
public record LobbySeatView(PlayerId id, String nickname, Pawn pawn, boolean host) {
}
