package com.landlord.live;

import com.landlord.rules.PlayerId;
import com.landlord.session.BoardView;
import com.landlord.session.PlayerView;

import java.util.List;
import java.util.Map;

/** What the server sends a phone. Every message is a JSON object with a {@code type}. */
public sealed interface ServerMessage {

    String type();

    /** Sent once, right after the socket opens, before the first view. */
    record Welcome(String type, PlayerId you, BoardView board) implements ServerMessage {
        public Welcome(PlayerId you, BoardView board) {
            this("welcome", you, board);
        }
    }

    /** The receiving player's own view, plus what just happened (events and notices, oldest first). */
    record View(String type, PlayerView view, List<Map<String, Object>> events, List<String> notices)
            implements ServerMessage {
        public View(PlayerView view, List<Map<String, Object>> events, List<String> notices) {
            this("view", view, events, notices);
        }
    }

    /** Only to the player whose command was refused. */
    record Rejected(String type, String reason) implements ServerMessage {
        public Rejected(String reason) {
            this("rejected", reason);
        }
    }

    /** Sent to a removed player's phone just before its socket is closed. */
    record Removed(String type, String message) implements ServerMessage {
        public static final String TEXT = "You were removed from the game";

        public Removed() {
            this("removed", TEXT);
        }
    }
}
