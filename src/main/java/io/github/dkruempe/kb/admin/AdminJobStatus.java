package org.example.kb.admin;

/** Lifecycle of an admin job. */
public enum AdminJobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED;

    public boolean running() {
        return this == QUEUED || this == RUNNING;
    }
}
