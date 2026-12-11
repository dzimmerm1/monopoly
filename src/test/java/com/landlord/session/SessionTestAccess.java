package com.landlord.session;

import io.quarkus.arc.ClientProxy;

/** Public wrappers over the session package's test hooks, for live and web tests. */
public final class SessionTestAccess {

    private SessionTestAccess() {
    }

    /** Adds a session built by the test (so the test holds every seat's token) to the registry bean. */
    public static void register(GameRegistry registry, GameSession session) {
        ClientProxy.unwrap(registry).register(session);
    }
}
