package com.landlord.rules;

/** Why a command was refused. Sent only to the player who sent the command. */
public record Rejected(String reason) {
}
