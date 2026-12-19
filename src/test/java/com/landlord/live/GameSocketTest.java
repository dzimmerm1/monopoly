package com.landlord.live;

import com.fasterxml.jackson.databind.JsonNode;
import com.landlord.rules.Game;
import com.landlord.rules.Pawn;
import com.landlord.rules.PlayerId;
import com.landlord.rules.RulesTestAccess;
import com.landlord.session.GameRegistry;
import com.landlord.session.GameSession;
import com.landlord.session.InviteCodes;
import com.landlord.session.Seat;
import com.landlord.session.SeatTokens;
import com.landlord.session.SessionTestAccess;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.websockets.next.BasicWebSocketConnector;
import io.quarkus.websockets.next.CloseReason;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.landlord.live.PhoneClient.WAIT;
import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
class GameSocketTest {

    private static final String[] NAMES = {"Dean", "Sam", "Lena", "Ann"};
    private static final int CHRISTIANA = 3;
    private static final int QUARRYVILLE = 6;
    private static final int WILLOW_STREET = 8;
    private static final int STRASBURG = 9;

    @TestHTTPResource("/")
    URI base;

    @Inject
    Instance<BasicWebSocketConnector> connectors;

    @Inject
    GameRegistry registry;

    @Inject
    TestClock clock;

    @Inject
    TestGameFactory factory;

    @Inject
    Ticker ticker;

    @Inject
    Broadcaster broadcaster;

    private GameSession session;
    private final List<Seat> seats = new ArrayList<>();
    private final List<PhoneClient> phones = new ArrayList<>();

    @BeforeEach
    void reset() {
        clock.set(TestClock.T0);
        factory.reset();
    }

    @AfterEach
    void closePhones() {
        phones.forEach(PhoneClient::close);
    }

    // ------------------------------------------------------------------ fixture

    /** A started game whose seats p1..pn play in that order; p1 (Dean) is the host. */
    private void startGame(int players) {
        String code = new InviteCodes(new SecureRandom()).next();
        session = new GameSession(code, factory, new SeatTokens(new SecureRandom()), clock.instant());
        for (int i = 0; i < players; i++) {
            seats.add(session.join(NAMES[i], Pawn.values()[i], clock.instant()));
        }
        SessionTestAccess.register(registry, session);
        session.start(seats.get(0).token(), clock.instant());
    }

    private Game game() {
        return session.game().orElseThrow();
    }

    private static PlayerId p(int n) {
        return new PlayerId("p" + n);
    }

    private PhoneClient connect(String token) {
        PhoneClient phone = new PhoneClient(connectors.get(), base, session.code(), token);
        phones.add(phone);
        return phone;
    }

    /** Connects player {@code n} and waits for its welcome and first view. */
    private PhoneClient phone(int n) {
        PhoneClient phone = connect(seats.get(n - 1).token());
        phone.next("welcome", WAIT);
        phone.next("view", WAIT);
        return phone;
    }

    /** Connects players 1..n, then waits until everyone's view shows everyone connected. */
    private List<PhoneClient> phones(int n) {
        List<PhoneClient> list = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            list.add(connect(seats.get(i - 1).token()));
        }
        for (PhoneClient phone : list) {
            phone.next(m -> "view".equals(m.path("type").asText()) && connectedCount(m) == n, WAIT);
        }
        return list;
    }

    private static int connectedCount(JsonNode viewMessage) {
        int count = 0;
        for (JsonNode seat : viewMessage.path("view").path("players")) {
            if (seat.path("connected").asBoolean()) {
                count++;
            }
        }
        return count;
    }

    private static boolean seatConnected(JsonNode viewMessage, String id) {
        for (JsonNode seat : viewMessage.path("view").path("players")) {
            if (id.equals(seat.path("id").asText())) {
                return seat.path("connected").asBoolean();
            }
        }
        throw new AssertionError("no seat " + id + " in " + viewMessage);
    }

    private static boolean hasEvent(JsonNode viewMessage, String type) {
        for (JsonNode e : viewMessage.path("events")) {
            if (type.equals(e.path("type").asText())) {
                return true;
            }
        }
        return false;
    }

    private static List<String> notices(JsonNode viewMessage) {
        List<String> out = new ArrayList<>();
        viewMessage.path("notices").forEach(n -> out.add(n.asText()));
        return out;
    }

    // ------------------------------------------------------------------ tests

    @Test
    void badTokenIsClosed() {
        startGame(2);
        PhoneClient noCookie = connect(null);
        CloseReason reason = noCookie.awaitClose();
        assertThat(reason.getCode()).isEqualTo(4401);
        assertThat(reason.getMessage()).isEqualTo("not a player in this game");

        PhoneClient wrongToken = connect("not-a-real-token");
        assertThat(wrongToken.awaitClose().getCode()).isEqualTo(4401);
    }

    @Test
    void welcomeThenView() {
        startGame(2);
        PhoneClient dean = connect(seats.get(0).token());

        JsonNode welcome = dean.next(WAIT);
        assertThat(welcome.path("type").asText()).isEqualTo("welcome");
        assertThat(welcome.path("you").asText()).isEqualTo("p1");
        assertThat(welcome.path("board").path("spaces")).hasSize(40);

        JsonNode view = dean.next(WAIT);
        assertThat(view.path("type").asText()).isEqualTo("view");
        assertThat(view.path("view").path("you").asText()).isEqualTo("p1");
        assertThat(view.path("view").path("yourCash").asInt()).isEqualTo(1500);
        assertThat(view.path("view").path("serverNow").asText()).isEqualTo(TestClock.T0.toString());
        assertThat(seatConnected(view, "p1")).isTrue();
    }

    @Test
    void rollReachesEveryone() {
        startGame(3);
        List<PhoneClient> all = phones(3);
        factory.push(1, 2);

        all.get(0).send("{\"type\":\"roll\"}");

        List<Long> versions = new ArrayList<>();
        for (PhoneClient phone : all) {
            JsonNode view = phone.next(m -> "view".equals(m.path("type").asText()) && hasEvent(m, "DiceRolled"), WAIT);
            JsonNode rolled = view.path("events").get(0);
            assertThat(rolled.path("type").asText()).isEqualTo("DiceRolled");
            assertThat(rolled.path("player").asText()).isEqualTo("p1");
            assertThat(rolled.path("d1").asInt() + rolled.path("d2").asInt()).isEqualTo(3);
            assertThat(notices(view)).contains("Dean rolled a 3.");
            versions.add(view.path("view").path("version").asLong());
        }
        assertThat(Set.copyOf(versions)).hasSize(1);
    }

    @Test
    void rejectionOnlyToSender() {
        startGame(3);
        List<PhoneClient> all = phones(3);
        all.forEach(PhoneClient::drain);

        all.get(1).send("{\"type\":\"roll\"}");

        JsonNode rejected = all.get(1).next(WAIT);
        assertThat(rejected.path("type").asText()).isEqualTo("rejected");
        assertThat(rejected.path("reason").asText()).isEqualTo("not your turn");
        all.get(0).expectNothing();
        all.get(2).expectNothing();
    }

    @Test
    void unparseableMessageIsRejected() {
        startGame(2);
        PhoneClient dean = phones(2).get(0);
        dean.drain();

        dean.send("{\"type\":\"flyToTheMoon\"}");
        assertThat(dean.next("rejected", WAIT).path("reason").asText()).isEqualTo("unknown message");
        dean.send("not json");
        assertThat(dean.next("rejected", WAIT).path("reason").asText()).isEqualTo("unknown message");
        dean.send("{\"type\":\"mortgage\"}");
        assertThat(dean.next("rejected", WAIT).path("reason").asText()).isEqualTo("unknown message");
    }

    /** Final review 4: an unexpected server error is refused like any other command and the socket stays open. */
    @Test
    void serverErrorIsRejectedAndSocketStaysOpen() {
        startGame(2);
        PhoneClient dean = phones(2).get(0);
        dean.drain();

        // Space 99 is off the board: the engine's board lookup throws instead of refusing.
        dean.send("{\"type\":\"build\",\"houses\":{\"99\":1}}");
        assertThat(dean.next("rejected", WAIT).path("reason").asText()).isEqualTo("something went wrong");

        long before = session.version();
        dean.send("{\"type\":\"touch\"}");
        assertThat(dean.viewAfter(before)).isNotNull();
        assertThat(dean.isOpen()).isTrue();
    }

    /** Final review 3: when publishes race, every phone still gets every one, in version order. */
    @Test
    void racingPublishesAllArrive() throws Exception {
        startGame(3);
        List<PhoneClient> all = phones(3);
        all.forEach(PhoneClient::drain);
        int threads = 8;
        int each = 25;
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        List<java.util.concurrent.Future<?>> jobs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int thread = t;
            jobs.add(pool.submit(() -> {
                go.await();
                for (int i = 0; i < each; i++) {
                    com.landlord.session.Update u = session.command(seats.get(0).token(),
                            new com.landlord.rules.Command.Touch(), clock.instant());
                    broadcaster.publish(session, new com.landlord.session.Update(u.version(), u.events(),
                            List.of("mark " + thread + "-" + i), u.removed(), u.changed()));
                }
                return null;
            }));
        }
        go.countDown();
        for (java.util.concurrent.Future<?> job : jobs) {
            job.get(30, java.util.concurrent.TimeUnit.SECONDS);
        }
        pool.shutdown();

        for (PhoneClient phone : all) {
            Set<String> marks = new HashSet<>();
            long lastVersion = -1;
            while (marks.size() < threads * each) {
                JsonNode view = phone.next("view", WAIT);
                long version = view.path("view").path("version").asLong();
                assertThat(version).as("views arrive in version order").isGreaterThanOrEqualTo(lastVersion);
                lastVersion = version;
                marks.addAll(notices(view));
            }
            assertThat(marks).hasSize(threads * each);
        }
    }

    @Test
    void twoTabsSameSeat() {
        startGame(2);
        PhoneClient tabA = phone(1);
        PhoneClient tabB = phone(1);
        PhoneClient sam = connect(seats.get(1).token());
        sam.next(m -> "view".equals(m.path("type").asText()) && connectedCount(m) == 2, WAIT);

        tabA.close();
        long before = session.version();
        tabB.send("{\"type\":\"touch\"}");               // either tab may act
        JsonNode samSees = sam.viewAfter(before);
        assertThat(seatConnected(samSees, "p1")).isTrue();
        assertThat(seatConnected(tabB.viewAfter(before), "p1")).isTrue();

        tabB.close();
        JsonNode away = sam.next(m -> "view".equals(m.path("type").asText()) && !seatConnected(m, "p1"), WAIT);
        assertThat(seatConnected(away, "p2")).isTrue();
    }

    @Test
    void bothTabsGetViews() {
        startGame(2);
        PhoneClient tabA = phone(1);
        PhoneClient tabB = phone(1);
        phone(2);
        factory.push(1, 2);
        long before = session.version();

        tabA.send("{\"type\":\"roll\"}");

        assertThat(hasEvent(tabA.viewAfter(before), "DiceRolled")).isTrue();
        assertThat(hasEvent(tabB.viewAfter(before), "DiceRolled")).isTrue();
    }

    @Test
    void reconnectGetsCurrentState() {
        startGame(2);
        List<PhoneClient> all = phones(2);
        PhoneClient dean = all.get(0);
        all.get(1).close();
        dean.next(m -> "view".equals(m.path("type").asText()) && !seatConnected(m, "p2"), WAIT);

        factory.push(1, 2);
        dean.send("{\"type\":\"roll\"}");
        JsonNode rolled = dean.next(m -> "view".equals(m.path("type").asText()) && hasEvent(m, "DiceRolled"), WAIT);
        long rollVersion = rolled.path("view").path("version").asLong();

        PhoneClient samAgain = connect(seats.get(1).token());
        samAgain.next("welcome", WAIT);
        JsonNode first = samAgain.next(WAIT);
        assertThat(first.path("type").asText()).isEqualTo("view");
        assertThat(first.path("view").path("version").asLong()).isGreaterThan(rollVersion);
        assertThat(first.path("view").path("lastRoll").get(0).asInt()).isEqualTo(1);
        assertThat(first.path("view").path("lastRoll").get(1).asInt()).isEqualTo(2);
        assertThat(first.path("view").path("recentNotices").get(0).asText()).isNotBlank();
        assertThat(notices(first)).isEmpty();
    }

    @Test
    void removedPhoneIsTold() {
        startGame(3);
        List<PhoneClient> all = phones(3);
        PhoneClient lena = all.get(2);
        long before = session.version();

        all.get(0).send("{\"type\":\"removePlayer\",\"player\":\"p3\"}");

        JsonNode removed = lena.next("removed", WAIT);
        assertThat(removed.path("message").asText()).isEqualTo("You were removed from the game");
        lena.awaitClose();
        JsonNode samSees = all.get(1).viewAfter(before);
        assertThat(notices(samSees)).contains("Lena was removed from the game.");

        PhoneClient again = connect(seats.get(2).token());
        assertThat(again.awaitClose().getCode()).isEqualTo(4401);
    }

    @Test
    void tickerDrivesForfeit() {
        startGame(3);
        List<PhoneClient> all = phones(3);
        long before = session.version();

        clock.advance(Duration.ofSeconds(61));
        ticker.tickAll();

        for (PhoneClient phone : all) {
            JsonNode view = phone.viewAfter(before);
            assertThat(notices(view)).contains("Dean's turn was forfeited.");
            assertThat(hasEvent(view, "TurnForfeited")).isTrue();
            assertThat(view.path("view").path("current").asText()).isEqualTo("p2");
        }
    }

    // ------------------------------------------------------------------ host settings and end of game (Task 12)

    @Test
    void hostEndsGameEveryoneGetsResults() {
        startGame(3);
        Game g = game();
        RulesTestAccess.setCash(g, p(1), 1237);
        RulesTestAccess.setCash(g, p(2), 1381);
        RulesTestAccess.setCash(g, p(3), 1453);
        noteCash();
        List<PhoneClient> all = phones(3);
        factory.push(1, 2);
        act(all, 1, "{\"type\":\"roll\"}");
        long before = session.version();

        all.get(0).send("{\"type\":\"endGame\"}");

        for (PhoneClient phone : all) {
            JsonNode over = phone.viewAfter(before);
            assertThat(over.path("view").path("phase").asText()).isEqualTo("GAME_OVER");
            assertThat(hasEvent(over, "GameOver")).isTrue();
            assertThat(notices(over)).contains("Game over. Lena wins!");
            JsonNode results = over.path("view").path("results");
            assertThat(results).hasSize(3);
            assertThat(results.get(0).path("player").asText()).isEqualTo("p3");
            assertThat(results.get(0).path("liquidationValue").asInt()).isEqualTo(1453);
            assertThat(results.get(1).path("player").asText()).isEqualTo("p2");
            assertThat(results.get(2).path("player").asText()).isEqualTo("p1");
        }
        for (int n = 1; n <= 3; n++) {
            List<JsonNode> history = all.get(n - 1).history();
            List<JsonNode> withOthersCash = history.stream()
                    .filter(m -> m.toString().contains("1381") && m.toString().contains("1453")
                            && m.toString().contains("1237"))
                    .toList();
            assertThat(withOthersCash).as("phone p%s: only the results carry everyone's cash", n)
                    .singleElement()
                    .satisfies(m -> assertThat(m.path("view").path("phase").asText()).isEqualTo("GAME_OVER"));
            auditPhone(n, history);
        }
    }

    @Test
    void hostPausesAndResumesForEveryone() {
        startGame(3);
        java.time.Instant started = clock.instant();
        List<PhoneClient> all = phones(3);

        act(all, 1, "{\"type\":\"pauseGame\"}");
        for (PhoneClient phone : all) {
            JsonNode view = lastView(phone);
            assertThat(view.path("paused").asBoolean()).isTrue();
            assertThat(view.path("recentNotices").get(0).asText()).isEqualTo("The host paused the game.");
        }
        assertThat(lastView(all.get(0)).path("legal").path("canResume").asBoolean()).isTrue();
        assertThat(lastView(all.get(1)).path("legal").path("canResume").asBoolean()).isFalse();

        clock.advance(Duration.ofSeconds(200));
        ticker.tickAll();
        assertThat(game().current().id()).isEqualTo(p(1));
        assertThat(refuse(all, 1, "{\"type\":\"roll\"}")).isEqualTo("the game is paused");
        assertThat(refuse(all, 2, "{\"type\":\"resumeGame\"}")).isEqualTo("only the host can do that");

        act(all, 1, "{\"type\":\"resumeGame\"}");
        for (PhoneClient phone : all) {
            JsonNode view = lastView(phone);
            assertThat(view.path("paused").asBoolean()).isFalse();
            assertThat(view.path("recentNotices").get(0).asText()).isEqualTo("The host resumed the game.");
            assertThat(java.time.Instant.parse(view.path("turnDeadline").asText()))
                    .isEqualTo(started.plusSeconds(60 + 200));
        }
    }

    @Test
    void nonHostSettingsRejected() {
        startGame(3);
        List<PhoneClient> all = phones(3);
        all.forEach(PhoneClient::drain);

        all.get(1).send("{\"type\":\"skipTurn\"}");
        assertThat(all.get(1).next("rejected", WAIT).path("reason").asText()).isEqualTo("only the host can do that");
        all.get(1).send("{\"type\":\"endGame\"}");
        assertThat(all.get(1).next("rejected", WAIT).path("reason").asText()).isEqualTo("only the host can do that");
        all.get(1).send("{\"type\":\"removePlayer\",\"player\":\"p3\"}");
        assertThat(all.get(1).next("rejected", WAIT).path("reason").asText()).isEqualTo("only the host can do that");

        JsonNode samView = lastView(all.get(1));
        assertThat(samView.path("youAreHost").asBoolean()).isFalse();
        assertThat(samView.path("legal").path("isHost").asBoolean()).isFalse();
        JsonNode deanView = lastView(all.get(0));
        assertThat(deanView.path("youAreHost").asBoolean()).isTrue();
        assertThat(deanView.path("legal").path("canEndGame").asBoolean()).isTrue();
        assertThat(deanView.path("legal").path("canSkipTurn").asBoolean()).isTrue();
        List<String> removable = new ArrayList<>();
        deanView.path("legal").path("removable").forEach(r -> removable.add(r.asText()));
        assertThat(removable).containsExactlyInAnyOrder("p2", "p3");
        all.get(0).expectNothing();
    }

    @Test
    void hostRemovedByForfeitsPassesGear() {
        startGame(3);
        List<PhoneClient> all = phones(3);

        // Dean, Sam and Lena each forfeit once; Dean's second forfeit in a row removes him.
        for (int i = 0; i < 4; i++) {
            long before = session.version();
            clock.advance(Duration.ofSeconds(61));
            ticker.tickAll();
            all.get(1).viewAfter(before);
        }

        assertThat(all.get(0).next("removed", WAIT).path("message").asText())
                .isEqualTo("You were removed from the game");
        JsonNode samSees = all.get(1).next(m -> "view".equals(m.path("type").asText())
                && m.path("view").path("youAreHost").asBoolean(), WAIT);
        assertThat(samSees.path("view").path("legal").path("isHost").asBoolean()).isTrue();
        assertThat(samSees.path("view").path("legal").path("canEndGame").asBoolean()).isTrue();
        assertThat(lastView(all.get(1)).path("recentNotices").toString())
                .contains("Dean was removed from the game.")
                .contains("Sam is now the host.");
        JsonNode lenaSees = lastView(all.get(2));
        assertThat(lenaSees.path("youAreHost").asBoolean()).isFalse();
    }

    // ------------------------------------------------------------------ cash privacy (Review Focus 1)

    private final Map<String, Set<Integer>> cashHeld = new HashMap<>();
    private final List<String> rejections = new ArrayList<>();

    private void noteCash() {
        game().players().forEach(pl -> cashHeld.computeIfAbsent(pl.id().value(), k -> new HashSet<>()).add(pl.cash()));
    }

    /** Sends an accepted command and waits until every phone has the resulting view. */
    private void act(List<PhoneClient> all, int sender, String json) {
        long before = session.version();
        all.get(sender - 1).send(json);
        for (PhoneClient phone : all) {
            phone.viewAfter(before);
        }
        noteCash();
    }

    /** Sends a refused command and returns the reason the sender got. */
    private String refuse(List<PhoneClient> all, int sender, String json) {
        all.get(sender - 1).send(json);
        String reason = all.get(sender - 1).next("rejected", WAIT).path("reason").asText();
        noteCash();
        return reason;
    }

    private JsonNode lastView(PhoneClient phone) {
        List<JsonNode> history = phone.history();
        for (int i = history.size() - 1; i >= 0; i--) {
            if ("view".equals(history.get(i).path("type").asText())) {
                return history.get(i).path("view");
            }
        }
        throw new AssertionError("no view yet");
    }

    @Test
    void noOtherCashInAnyMessage() {
        startGame(3);
        Game g = game();
        RulesTestAccess.setCash(g, p(1), 1237);
        RulesTestAccess.setCash(g, p(2), 1381);
        RulesTestAccess.setCash(g, p(3), 1453);
        RulesTestAccess.giveDeed(g, QUARRYVILLE, p(1), 0, false);
        RulesTestAccess.giveDeed(g, WILLOW_STREET, p(1), 0, false);
        RulesTestAccess.giveDeed(g, STRASBURG, p(1), 0, false);
        noteCash();
        List<PhoneClient> all = phones(3);

        // Dean buys, builds and mortgages
        factory.push(1, 2);
        act(all, 1, "{\"type\":\"roll\"}");
        act(all, 1, "{\"type\":\"buy\"}");
        act(all, 1, "{\"type\":\"build\",\"houses\":{\"6\":1,\"8\":1}}");
        act(all, 1, "{\"type\":\"mortgage\",\"space\":" + CHRISTIANA + "}");

        // Dean asks Sam for more than Sam has: only Sam's Accept is blocked, the trader is never told why
        act(all, 1, "{\"type\":\"proposeTrade\",\"partner\":\"p2\",\"terms\":{\"getCash\":1400}}");
        assertThat(lastView(all.get(1)).path("legal").path("canAcceptTrade").asBoolean()).isFalse();
        assertThat(lastView(all.get(1)).path("trade").path("terms").path("getCash").asInt()).isEqualTo(1400);
        assertThat(lastView(all.get(2)).path("trade").path("terms").isNull()).isTrue();
        rejections.add(refuse(all, 2, "{\"type\":\"acceptTrade\"}"));      // Sam's own shortfall
        act(all, 2, "{\"type\":\"counterTrade\",\"terms\":{\"getCash\":50}}");
        act(all, 1, "{\"type\":\"counterTrade\",\"terms\":{\"getCash\":1400}}");
        act(all, 2, "{\"type\":\"declineTrade\"}");

        // A stale offer (ruling R11): Sam's cash drops after his counter. Dean's Accept stays on, and accepting
        // cancels the trade for everyone without a reason, instead of telling Dean the deal is impossible.
        act(all, 1, "{\"type\":\"proposeTrade\",\"partner\":\"p2\",\"terms\":{\"getCash\":100}}");
        act(all, 2, "{\"type\":\"counterTrade\",\"terms\":{\"getCash\":100}}");
        RulesTestAccess.setCash(g, p(2), 97);
        noteCash();
        long beforeAccept = session.version();
        all.get(0).send("{\"type\":\"acceptTrade\"}");
        for (PhoneClient phone : all) {
            JsonNode cancelled = phone.viewAfter(beforeAccept);
            assertThat(hasEvent(cancelled, "TradeCancelled")).isTrue();
            assertThat(notices(cancelled)).containsExactly("The trade between Dean and Sam was cancelled.");
            assertThat(cancelled.path("view").path("trade").isNull()).isTrue();
        }
        assertThat(all.get(0).history()).noneMatch(m -> "rejected".equals(m.path("type").asText()));
        RulesTestAccess.setCash(g, p(2), 1381);
        noteCash();

        // Sam lands on Dean's Quarryville; Dean calls rent and Sam pays
        act(all, 1, "{\"type\":\"endTurn\"}");
        factory.push(2, 4);
        act(all, 2, "{\"type\":\"roll\"}");
        act(all, 1, "{\"type\":\"callRent\"}");
        act(all, 2, "{\"type\":\"payDebt\"}");
        act(all, 2, "{\"type\":\"endTurn\"}");

        // Lena waits out the roll countdown Sam's landing started (5 s animation allowance + 5 s), draws a card,
        // then her turn is forfeited by the ticker
        clock.advance(Duration.ofSeconds(11));
        factory.push(3, 4);
        act(all, 3, "{\"type\":\"roll\"}");
        assertThat(lastView(all.get(0)).path("recentNotices").toString()).contains("Lena drew Market Day");
        long before = session.version();
        clock.advance(Duration.ofSeconds(66));
        ticker.tickAll();
        for (PhoneClient phone : all) {
            assertThat(notices(phone.viewAfter(before))).contains("Lena's turn was forfeited.");
        }
        noteCash();

        for (int n = 1; n <= 3; n++) {
            auditPhone(n, all.get(n - 1).history());
        }
        assertThat(rejections).contains("not enough cash");
    }

    private void auditPhone(int n, List<JsonNode> history) {
        String me = "p" + n;
        Set<Integer> othersCash = new HashSet<>();
        cashHeld.forEach((id, values) -> {
            if (!id.equals(me)) {
                othersCash.addAll(values);
            }
        });
        List<String> otherNames = new ArrayList<>();
        for (Seat s : seats) {
            if (!s.id().value().equals(me)) {
                otherNames.add(s.nickname());
                otherNames.add(s.id().value());
            }
        }
        assertThat(history).isNotEmpty();
        for (JsonNode received : history) {
            JsonNode message = withoutResults(received);
            List<String> problems = new ArrayList<>();
            cashFieldNames(message, "", problems);
            String type = message.path("type").asText();
            if ("view".equals(type)) {
                List<Integer> numbers = new ArrayList<>();
                numbersIn(message.path("view"), "view", numbers);
                numbersIn(message.path("events"), "events", numbers);
                numbers.stream().filter(othersCash::contains)
                        .forEach(v -> problems.add("another player's cash " + v + " appears"));
                List<String> texts = new ArrayList<>();
                message.path("notices").forEach(t -> texts.add(t.asText()));
                message.path("view").path("recentNotices").forEach(t -> texts.add(t.asText()));
                for (String t : texts) {
                    for (int v : othersCash) {
                        if (t.contains("$" + v)) {
                            problems.add("notice mentions another player's cash: " + t);
                        }
                    }
                }
            }
            if ("rejected".equals(type)) {
                String reason = message.path("reason").asText().toLowerCase(Locale.ROOT);
                for (String other : otherNames) {
                    if (reason.matches(".*\\b" + other.toLowerCase(Locale.ROOT) + "\\b.*")) {
                        problems.add("rejection mentions " + other + ": " + reason);
                    }
                }
            }
            assertThat(problems).as("phone %s, message %s", me, message).isEmpty();
        }
    }

    /**
     * A copy of the message without the final results (view.results and the GameOver event's results), the
     * one place everyone's worth may appear; the rest of a game-over message is audited like any other.
     */
    private static JsonNode withoutResults(JsonNode message) {
        JsonNode copy = message.deepCopy();
        if (copy.path("view") instanceof com.fasterxml.jackson.databind.node.ObjectNode view) {
            view.remove("results");
        }
        for (JsonNode e : copy.path("events")) {
            if ("GameOver".equals(e.path("type").asText())
                    && e instanceof com.fasterxml.jackson.databind.node.ObjectNode gameOver) {
                gameOver.remove("results");
            }
        }
        return copy;
    }

    /**
     * Rulings R6 and R10: only view.yourCash may be named like cash, apart from giveCash/getCash in the offered
     * terms (view.trade.terms) and in the public final deal (the terms of a TradeCompleted event).
     */
    private static void cashFieldNames(JsonNode node, String path, List<String> problems) {
        cashFieldNames(node, path, false, problems);
    }

    private static void cashFieldNames(JsonNode node, String path, boolean dealTerms, List<String> problems) {
        if (node.isObject()) {
            boolean completedDeal = path.equals("events[]") && "TradeCompleted".equals(node.path("type").asText());
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> f = fields.next();
                String name = f.getKey();
                String child = path.isEmpty() ? name : path + "." + name;
                if (name.toLowerCase(Locale.ROOT).contains("cash")) {
                    boolean own = child.equals("view.yourCash");
                    boolean termsAmount = (path.equals("view.trade.terms") || dealTerms)
                            && (name.equals("giveCash") || name.equals("getCash"));
                    if (!own && !termsAmount) {
                        problems.add("field " + child);
                    }
                }
                cashFieldNames(f.getValue(), child, completedDeal && name.equals("terms"), problems);
            }
        } else if (node.isArray()) {
            node.forEach(e -> cashFieldNames(e, path + "[]", false, problems));
        }
    }

    private static void numbersIn(JsonNode node, String path, List<Integer> out) {
        if (path.equals("view.results") || path.equals("view.yourCash")) {
            return;
        }
        if (node.isNumber()) {
            out.add(node.asInt());
        } else if (node.isObject()) {
            node.fields().forEachRemaining(f -> numbersIn(f.getValue(), path + "." + f.getKey(), out));
        } else if (node.isArray()) {
            node.forEach(e -> numbersIn(e, path + "[]", out));
        }
    }
}
