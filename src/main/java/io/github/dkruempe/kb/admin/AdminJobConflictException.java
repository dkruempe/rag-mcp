package io.github.dkruempe.kb.admin;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** Thrown when a second mutating admin job is started. */
@ResponseStatus(HttpStatus.CONFLICT)
public class AdminJobConflictException extends RuntimeException {

    public AdminJobConflictException(String message) {
        super(message);
    }
}
