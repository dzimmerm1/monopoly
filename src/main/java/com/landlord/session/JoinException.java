package com.landlord.session;

/** A lobby request was refused; the message is shown to the user. */
public class JoinException extends RuntimeException {

    public JoinException(String message) {
        super(message);
    }
}
