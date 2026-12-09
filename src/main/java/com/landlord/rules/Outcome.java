package com.landlord.rules;

import java.util.List;

/** The events caused by one accepted command or tick. */
public record Outcome(List<Event> events) {
    public Outcome {
        events = List.copyOf(events);
    }
}
