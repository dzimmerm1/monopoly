package com.landlord.rules;

/** Thrown by {@link Game#apply} when a command is refused. The game is left unchanged. */
public final class RejectedException extends RuntimeException {

    private final Rejected rejected;

    public RejectedException(String reason) {
        super(reason, null, false, false);
        this.rejected = new Rejected(reason);
    }

    public Rejected rejected() {
        return rejected;
    }
}
