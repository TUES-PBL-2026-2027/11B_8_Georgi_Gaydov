package com.setforge.domain.session;

import com.setforge.domain.model.SessionStatus;

public final class CompletedState implements SessionState {
    @Override
    public SessionStatus getStatus() {
        return SessionStatus.COMPLETED;
    }
}
