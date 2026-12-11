package com.landlord.session;

import com.landlord.rules.Command;
import com.landlord.rules.Event;
import com.landlord.rules.Game;
import com.landlord.rules.Pawn;
import com.landlord.rules.PlayerId;
import com.landlord.rules.RejectedException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionCommandTest {

    private static final Instant T0 = SessionFixture.T0;

    private final SessionFixture fx = new SessionFixture();
    private GameSession session;
    private Game game;
    private final List<Seat> seats = new ArrayList<>();

    private void startGame(int players) {
        session = fx.session("ABCDE");
        for (int i = 1; i <= players; i++) {
            seats.add(session.join("P" + i, Pawn.values()[i - 1], T0));
        }
        session.start(seats.get(0).token(), T0);
        game = session.game().orElseThrow();
    }

    private Seat seatOf(PlayerId id) {
        return seats.stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    private Seat currentSeat() {
        return seatOf(game.current().id());
    }

    private Seat otherSeat() {
        PlayerId cur = game.current().id();
        return seats.stream().filter(s -> !s.id().equals(cur)).findFirst().orElseThrow();
    }

    private static Instant at(long seconds) {
        return T0.plusSeconds(seconds);
    }

    @Test
    void commandBumpsVersionAndReturnsNotices() {
        startGame(2);
        fx.dice.add(1, 2);
        long before = session.version();
        Seat cur = currentSeat();

        Update u = session.command(cur.token(), new Command.Roll(), at(5));

        assertThat(u.changed()).isTrue();
        assertThat(u.version()).isEqualTo(before + 1);
        assertThat(session.version()).isEqualTo(before + 1);
        assertThat(u.events()).anyMatch(e -> e instanceof Event.DiceRolled);
        assertThat(u.notices()).contains(cur.nickname() + " rolled a 3.");
        assertThat(session.lastActivity()).isEqualTo(at(5));
        assertThat(session.viewFor(cur.id(), Set.of(), at(5)).recentNotices())
                .contains(cur.nickname() + " rolled a 3.");
    }

    @Test
    void touchIsAChangeWithoutEvents() {
        startGame(2);
        long before = session.version();
        Update u = session.command(currentSeat().token(), new Command.Touch(), at(5));
        assertThat(u.events()).isEmpty();
        assertThat(u.notices()).isEmpty();
        assertThat(u.changed()).isTrue();
        assertThat(session.version()).isEqualTo(before + 1);
    }

    @Test
    void rejectionChangesNothing() {
        startGame(2);
        long before = session.version();
        Instant activity = session.lastActivity();
        Seat off = otherSeat();

        assertThatThrownBy(() -> session.command(off.token(), new Command.Roll(), at(5)))
                .isInstanceOf(RejectedException.class)
                .hasMessage("not your turn");

        assertThat(session.version()).isEqualTo(before);
        assertThat(session.lastActivity()).isEqualTo(activity);
    }

    @Test
    void unknownOrRemovedTokenRejected() {
        startGame(3);
        GameRegistry registry = fx.registry(() -> T0);
        assertThatThrownBy(() -> session.command("nope", new Command.Touch(), at(1)))
                .isInstanceOf(RejectedException.class)
                .hasMessage("not a player in this game");
        assertThatThrownBy(() -> session.command(null, new Command.Touch(), at(1)))
                .isInstanceOf(RejectedException.class)
                .hasMessage("not a player in this game");

        Seat host = seats.get(0);
        Seat gone = seats.get(1);
        session.command(host.token(), new Command.RemovePlayer(gone.id()), at(2));

        assertThatThrownBy(() -> session.command(gone.token(), new Command.Touch(), at(3)))
                .isInstanceOf(RejectedException.class)
                .hasMessage("You were removed from the game");
        assertThat(registryWith(registry, session).seat("ABCDE", gone.token())).isEmpty();
        assertThat(registryWith(registry, session).seat("ABCDE", host.token())).isPresent();
    }

    /** A registry that holds our session, since sessions are normally created through it. */
    private GameRegistry registryWith(GameRegistry registry, GameSession s) {
        GameRegistry r = fx.registry(() -> T0);
        r.register(s);
        return r;
    }

    @Test
    void removedTriggersRemovedSet() {
        startGame(3);
        Seat gone = seats.get(2);
        Update u = session.command(seats.get(0).token(), new Command.RemovePlayer(gone.id()), at(2));
        assertThat(u.removed()).containsExactly(gone.id());
        assertThat(u.notices()).contains("P3 was removed from the game.");
    }

    @Test
    void tickProducesForfeitNotice() {
        startGame(2);
        Seat cur = currentSeat();
        long before = session.version();

        Update quiet = session.tick(at(30));
        assertThat(quiet.changed()).isFalse();
        assertThat(quiet.events()).isEmpty();
        assertThat(session.version()).isEqualTo(before);

        Update u = session.tick(at(31));
        assertThat(u.changed()).isTrue();
        assertThat(u.notices()).contains(cur.nickname() + "'s turn was forfeited.");
        assertThat(u.version()).isEqualTo(before + 1);
        assertThat(session.version()).isEqualTo(before + 1);
        assertThat(session.lastActivity()).isEqualTo(at(31));
    }

    @Test
    void tickBeforeStartDoesNothing() {
        session = fx.session("ABCDE");
        session.join("P1", Pawn.values()[0], T0);
        long before = session.version();
        assertThat(session.tick(at(100)).changed()).isFalse();
        assertThat(session.version()).isEqualTo(before);
    }

    @Test
    void statusOverAfterGameOver() {
        startGame(2);
        assertThat(session.status()).isEqualTo(GameSession.Status.PLAYING);
        Update u = session.command(seats.get(0).token(), new Command.EndGameEarly(), at(5));
        assertThat(u.events()).anyMatch(e -> e instanceof Event.GameOver);
        assertThat(session.status()).isEqualTo(GameSession.Status.OVER);
        assertThat(session.viewFor(seats.get(0).id(), Set.of(), at(6)).results()).isNotNull();
        assertThat(session.tick(at(500)).changed()).isFalse();
    }

    @Test
    void recentNoticesKeepTheLastTwentyNewestFirst() {
        startGame(2);
        // each host skip adds a skipped and a turn-started notice, and never counts as a forfeit
        for (int i = 1; i <= 12; i++) {
            session.command(seats.get(0).token(), new Command.SkipTurn(), at(i));
        }
        List<String> notices = session.viewFor(seats.get(0).id(), Set.of(), at(500)).recentNotices();
        assertThat(notices).hasSize(20);
        // newest first: the last event of the last tick is a TurnStarted
        assertThat(notices.get(0)).endsWith("'s turn.");
    }

    @Test
    void connectionChangeIsTrackedAndVersioned() {
        startGame(2);
        long before = session.version();
        session.noteConnected(seats.get(0).id(), true);
        assertThat(session.version()).isEqualTo(before + 1);
        assertThat(session.connected()).containsExactly(seats.get(0).id());
        session.noteConnected(seats.get(0).id(), true);
        assertThat(session.version()).isEqualTo(before + 1);
        session.noteConnected(seats.get(0).id(), false);
        assertThat(session.connected()).isEmpty();
    }

    @Test
    void concurrentCommandsSerialize() throws Exception {
        startGame(2);
        for (int i = 0; i < 100; i++) {
            fx.dice.add(1, 2);                      // never doubles, so at most one roll per turn
        }
        Seat cur = currentSeat();
        long base = session.version();
        int threads = 8;
        int perThread = 50;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        List<Throwable> unexpected = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Thread> all = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int n = t;
            Thread th = new Thread(() -> {
                ready.countDown();
                try {
                    go.await();
                    for (int i = 0; i < perThread; i++) {
                        Command c = (i + n) % 5 == 0 ? new Command.Roll() : new Command.Touch();
                        try {
                            session.command(cur.token(), c, at(5));
                            accepted.incrementAndGet();
                        } catch (RejectedException expected) {
                            // fine: a second roll in the same turn
                        }
                    }
                } catch (Throwable e) {
                    unexpected.add(e);
                }
            });
            th.start();
            all.add(th);
        }
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        for (Thread th : all) {
            th.join(30_000);
            assertThat(th.isAlive()).isFalse();
        }

        assertThat(unexpected).isEmpty();
        assertThat(accepted.get()).isGreaterThanOrEqualTo(threads * perThread / 2);
        assertThat(session.version()).isEqualTo(base + accepted.get());
    }
}
