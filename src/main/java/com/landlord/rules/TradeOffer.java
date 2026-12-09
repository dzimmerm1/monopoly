package com.landlord.rules;

import java.time.Instant;

/** An open trade. {@code awaiting} must accept, decline or counter before {@code deadline} (spec §5.4). */
public record TradeOffer(PlayerId trader, PlayerId partner, Terms terms, PlayerId awaiting, Instant deadline) {
}
