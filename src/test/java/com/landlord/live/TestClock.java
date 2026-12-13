package com.landlord.live;

import io.quarkus.test.Mock;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;

/** A clock the tests move by hand. Replaces the system clock in every @QuarkusTest. */
@Mock
@ApplicationScoped
public class TestClock implements InstantSource {

    public static final Instant T0 = Instant.parse("2026-01-01T12:00:00Z");

    private volatile Instant now = T0;

    @Override
    public Instant instant() {
        return now;
    }

    public void set(Instant instant) {
        now = instant;
    }

    public void advance(Duration by) {
        now = now.plus(by);
    }
}
