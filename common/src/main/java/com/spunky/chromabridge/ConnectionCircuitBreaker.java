package com.spunky.chromabridge;

import java.util.concurrent.atomic.AtomicReference;

public final class ConnectionCircuitBreaker {
    public enum State {
        CONNECTED,
        DISCONNECTED
    }

    private final AtomicReference<State> state = new AtomicReference<>(State.DISCONNECTED);

    public State state() {
        return state.get();
    }

    public boolean markConnected() {
        return state.getAndSet(State.CONNECTED) != State.CONNECTED;
    }

    public boolean markDisconnected() {
        return state.getAndSet(State.DISCONNECTED) != State.DISCONNECTED;
    }

    public boolean canRelay() {
        return state.get() == State.CONNECTED;
    }
}
