package com.landlord.web;

import com.landlord.session.Seat;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

/** The {@code ll_seat_<CODE>} cookie that proves which seat a browser holds (spec §9.5). */
public final class SeatCookies {

    static final String PREFIX = "ll_seat_";
    static final int MAX_AGE_SECONDS = 6 * 60 * 60;

    private SeatCookies() {
    }

    /**
     * Sends the cookie as a raw Set-Cookie header: ExternalContext.addResponseCookie on MyFaces 4.1 + Undertow
     * drops a SameSite attribute, and spec §9.5 needs SameSite=Strict. Tokens are base64url, so safe in a header.
     */
    public static void write(String code, String token) {
        setCookie(code, token, MAX_AGE_SECONDS);
    }

    /** Expires the cookie, with the same attributes it was written with. */
    public static void clear(String code) {
        setCookie(code, "", 0);
    }

    private static void setCookie(String code, String value, int maxAgeSeconds) {
        String header = name(code) + "=" + value + "; Path=/; Max-Age=" + maxAgeSeconds
                + "; HttpOnly; SameSite=Strict";
        FacesContext.getCurrentInstance().getExternalContext().addResponseHeader("Set-Cookie", header);
    }

    public static Optional<String> read(String code) {
        Object cookie = FacesContext.getCurrentInstance().getExternalContext()
                .getRequestCookieMap().get(name(code));
        if (cookie instanceof jakarta.servlet.http.Cookie c) {
            return Optional.ofNullable(c.getValue());
        }
        return Optional.empty();
    }

    /**
     * The seat this browser holds in the game, or empty after sending the visitor to the start page. Pages call
     * this first, so that the "no valid seat cookie" rule lives here only. A removed player's cookie is expired on
     * the way out: their token no longer works anywhere (spec §7.5).
     */
    public static Optional<Seat> currentSeatOrRedirect(HomeService home, String code) {
        Optional<String> token = read(code);
        Optional<Seat> seat = token.flatMap(t -> home.seat(code, t));
        if (seat.isEmpty()) {
            if (token.map(t -> home.removed(code, t)).orElse(false)) {
                clear(code);
            }
            redirect("/index.xhtml");
        }
        return seat;
    }

    static void redirect(String path) {
        ExternalContext external = FacesContext.getCurrentInstance().getExternalContext();
        try {
            external.redirect(external.getRequestContextPath() + path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String name(String code) {
        return PREFIX + HomeService.normalize(code);
    }
}
