package org.example.kb.admin;

/** Thrown when a second mutating admin job is started. */
public class AdminJobConflictException extends RuntimeException {

    public AdminJobConflictException(String message) {
        super(message);
    }
}
