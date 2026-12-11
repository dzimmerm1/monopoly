package com.landlord.session;

import com.landlord.rules.Event;
import com.landlord.rules.PlayerId;

import java.util.List;
import java.util.Set;

/**
 * What one accepted command or tick did. {@code notices} are the public texts to show, oldest first;
 * {@code removed} are players who just left the game, so their sockets can be closed;
 * {@code changed} says whether views must be pushed again.
 */
public record Update(long version, List<Event> events, List<String> notices, Set<PlayerId> removed,
                     boolean changed) {
    public Update {
        events = List.copyOf(events);
        notices = List.copyOf(notices);
        removed = Set.copyOf(removed);
    }
}
