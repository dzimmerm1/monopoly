package com.landlord.rules;

/** What a card does when drawn (spec §6.8, §9.6). */
public sealed interface CardAction {

    /** Advance forward to the space, collecting $200 if Start is passed. */
    record MoveTo(int index) implements CardAction {
    }

    /** Move by a number of spaces; negative goes back and never collects for Start. */
    record MoveBy(int steps) implements CardAction {
    }

    /** Advance forward to the nearest space of this type. */
    record MoveToNearest(SpaceType type) implements CardAction {
    }

    record Collect(int amount) implements CardAction {
    }

    record Pay(int amount) implements CardAction {
    }

    record PayEachPlayer(int amount) implements CardAction {
    }

    record CollectFromEachPlayer(int amount) implements CardAction {
    }

    record Repairs(int perHouse, int perHotel) implements CardAction {
    }

    record GoToJail() implements CardAction {
    }

    record JailFree() implements CardAction {
    }
}
