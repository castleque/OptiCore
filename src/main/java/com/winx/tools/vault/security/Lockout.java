package com.winx.tools.vault.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** After 5 wrong passwords in a row, no attempt is accepted for 30 seconds. */
public final class Lockout {

    public static final int TRIES = 5;
    public static final Duration PAUSE = Duration.ofSeconds(30);

    private final Clock clock;
    private int wrong;
    private Instant until = Instant.MIN;

    public Lockout(Clock clock) {
        this.clock = clock;
    }

    /** Seconds left before the next attempt; 0 when one may try now. */
    public synchronized long waitSeconds() {
        Duration left = Duration.between(clock.instant(), until);
        return left.isNegative() || left.isZero() ? 0 : (left.toMillis() + 999) / 1000;
    }

    public synchronized void failed() {
        if (++wrong >= TRIES) {
            wrong = 0;
            until = clock.instant().plus(PAUSE);
        }
    }

    public synchronized void succeeded() {
        wrong = 0;
        until = Instant.MIN;
    }
}
