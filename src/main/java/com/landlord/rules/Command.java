package com.landlord.rules;

/** A player's intent (spec §9.2). The engine decides whether it is legal. */
public sealed interface Command {

    record Roll() implements Command { }

    record EndTurn() implements Command { }

    record Buy() implements Command { }

    record Pass() implements Command { }

    record CallRent() implements Command { }

    record PayDebt() implements Command { }
}
