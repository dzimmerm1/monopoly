package com.landlord.session;

import java.security.SecureRandom;
import java.util.Base64;

/** Makes seat tokens: 128 random bits, base64url without padding. */
public final class SeatTokens {

    private final SecureRandom random;

    public SeatTokens(SecureRandom random) {
        this.random = random;
    }

    public String next() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
