package com.landlord.live;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.websockets.next.BasicWebSocketConnector;
import io.quarkus.websockets.next.CloseReason;
import io.quarkus.websockets.next.WebSocketClientConnection;

import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** One phone's socket in a test: sends JSON and collects every message it receives. */
final class PhoneClient implements AutoCloseable {

    static final Duration WAIT = Duration.ofSeconds(5);
    static final Duration QUIET = Duration.ofMillis(500);

    private static final ObjectMapper JSON = new ObjectMapper();

    private final LinkedBlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
    private final List<JsonNode> history = new CopyOnWriteArrayList<>();
    private final CompletableFuture<CloseReason> closed = new CompletableFuture<>();
    private final WebSocketClientConnection connection;

    /** {@code token} null connects without a seat cookie. */
    PhoneClient(BasicWebSocketConnector connector, URI base, String code, String token) {
        if (token != null) {
            connector.addHeader("Cookie", "other=1; ll_seat_" + code + "=" + token);
        }
        // Callbacks on the event loop, one at a time, so messages are queued in the order they arrived.
        connection = connector.baseUri(base)
                .executionModel(BasicWebSocketConnector.ExecutionModel.NON_BLOCKING)
                .path("/ws/games/" + code)
                .onTextMessage((c, m) -> {
                    try {
                        JsonNode node = JSON.readTree(m);
                        history.add(node);
                        queue.add(node);
                    } catch (java.io.IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .onClose((c, reason) -> closed.complete(reason))
                .connectAndAwait();
    }

    void send(String json) {
        connection.sendTextAndAwait(json);
    }

    /** The next message of any type. */
    JsonNode next(Duration timeout) {
        try {
            JsonNode node = queue.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (node == null) {
                throw new AssertionError("no message within " + timeout);
            }
            return node;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /** The next message of {@code type}, skipping others. */
    JsonNode next(String type, Duration timeout) {
        return next(m -> type.equals(m.path("type").asText()), timeout);
    }

    /** The next message matching {@code test}, skipping others. */
    JsonNode next(Predicate<JsonNode> test, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            while (true) {
                long left = deadline - System.nanoTime();
                JsonNode node = left <= 0 ? null : queue.poll(left, TimeUnit.NANOSECONDS);
                if (node == null) {
                    throw new AssertionError("no matching message within " + timeout + "; history: " + history);
                }
                if (test.test(node)) {
                    return node;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /** The next {@code view} whose version is above {@code version}. */
    JsonNode viewAfter(long version) {
        return next(m -> "view".equals(m.path("type").asText()) && m.path("view").path("version").asLong() > version,
                WAIT);
    }

    /** Fails if anything arrives within {@code QUIET}. */
    void expectNothing() {
        try {
            JsonNode node = queue.poll(QUIET.toMillis(), TimeUnit.MILLISECONDS);
            if (node != null) {
                throw new AssertionError("expected no message, got " + node);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /** Forgets queued messages (the history keeps them). */
    void drain() {
        queue.clear();
    }

    List<JsonNode> history() {
        return List.copyOf(history);
    }

    CloseReason awaitClose() {
        try {
            return closed.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            throw new AssertionError("socket not closed within " + WAIT, e);
        }
    }

    boolean isOpen() {
        return connection.isOpen();
    }

    @Override
    public void close() {
        if (connection.isOpen()) {
            connection.closeAndAwait();
        }
    }
}
