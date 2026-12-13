package com.landlord.live;

import com.landlord.session.GameRegistry;
import com.landlord.session.GameSession;
import com.landlord.session.Update;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Set;
import java.util.stream.Collectors;

/** Drives every game's timers once a second, and drops idle games once a minute. */
@ApplicationScoped
public class Ticker {

    private static final Logger LOG = Logger.getLogger(Ticker.class);
    static final Duration IDLE_SWEEP = Duration.ofMinutes(1);

    @Inject
    GameRegistry registry;

    @Inject
    Broadcaster broadcaster;

    @Inject
    InstantSource clock;

    private Instant lastSweep;

    @Scheduled(every = "1s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public synchronized void tickAll() {
        Instant now = clock.instant();
        for (GameSession s : registry.all()) {
            if (s.status() != GameSession.Status.PLAYING) {
                continue;
            }
            try {
                Update u = s.tick(now);
                if (u.changed()) {
                    broadcaster.publish(s, u);
                }
            } catch (RuntimeException e) {
                LOG.errorf(e, "tick failed for game %s", s.code());
            }
        }
        if (lastSweep == null || !now.isBefore(lastSweep.plus(IDLE_SWEEP))) {
            lastSweep = now;
            registry.removeIdle(now);
            Set<String> live = registry.all().stream().map(GameSession::code).collect(Collectors.toSet());
            broadcaster.closeGamesNotIn(live);
        }
    }
}
