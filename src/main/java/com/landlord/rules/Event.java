package com.landlord.rules;

/** Something that happened. Events never carry a balance (spec §4.4), except GameOver. */
public sealed interface Event {

    record TurnStarted(PlayerId player) implements Event { }

    record DiceRolled(PlayerId player, int d1, int d2) implements Event { }

    record Moved(PlayerId player, int from, int to, boolean passedStart) implements Event { }

    record WentToJail(PlayerId player) implements Event { }

    record TurnEnded(PlayerId player) implements Event { }

    record Bought(PlayerId player, int space, int price) implements Event { }

    record Passed(PlayerId player, int space) implements Event { }
}
