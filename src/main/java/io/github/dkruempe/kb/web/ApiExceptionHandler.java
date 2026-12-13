package io.github.dkruempe.kb.web;

import io.github.dkruempe.kb.admin.AdminJobConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;

/** Consistent JSON errors for the React API; internals stay in the server log. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest()
                .body(new ApiError("bad_request", safe(exception.getMessage(),
                        "The request could not be processed.")));
    }

    @ExceptionHandler(io.github.dkruempe.kb.store.OptimizerConflictException.class)
    public ResponseEntity<ApiError> optimizerConflict(
            io.github.dkruempe.kb.store.OptimizerConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("optimizer_conflict", exception.getMessage()));
    }

    @ExceptionHandler(io.github.dkruempe.kb.store.RankingProfileConflictException.class)
    public ResponseEntity<ApiError> rankingConflict(
            io.github.dkruempe.kb.store.RankingProfileConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("ranking_conflict", exception.getMessage()));
    }

    @ExceptionHandler(io.github.dkruempe.kb.search.SearchException.class)
    public ResponseEntity<ApiError> search(
            io.github.dkruempe.kb.search.SearchException exception) {
        if (io.github.dkruempe.kb.search.SearchException.INVALID_QUERY.equals(exception.code())) {
            return ResponseEntity.badRequest()
                    .body(new ApiError("invalid_query",
                            "The search query is not valid. Remove a lone AND/OR/NOT operator "
                                    + "or an unbalanced quote and try again."));
        }
        log.warn("Search backend error", exception);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiError("search_backend_error",
                        "The search index is temporarily unavailable. Try again."));
    }

    @ExceptionHandler(AdminJobConflictException.class)
    public ResponseEntity<ApiError> conflict(AdminJobConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("job_conflict", safe(exception.getMessage(),
                        "Another admin job is running.")));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> notFound(NoResourceFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("not_found", "Resource not found."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> responseStatus(ResponseStatusException exception) {
        HttpStatus status = HttpStatus.resolve(exception.getStatusCode().value());
        HttpStatus effective = status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
        return ResponseEntity.status(effective)
                .body(new ApiError(effective.name().toLowerCase(java.util.Locale.ROOT),
                        safe(exception.getReason(), effective.getReasonPhrase())));
    }

    /**
     * A client that navigated away while an SSE progress stream was open is not
     * a server error, and the response is no longer writable. Silently end it.
     */
    @ExceptionHandler(org.springframework.web.context.request.async.AsyncRequestNotUsableException.class)
    public void clientDisconnected(
            org.springframework.web.context.request.async.AsyncRequestNotUsableException exception) {
        // No body: the response is already committed/closed.
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception exception) {
        log.warn("Unhandled API error", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiError("internal_error",
                        "The request failed. Try again. If it keeps failing, open System "
                                + "diagnostics or check the server log."));
    }

    private static String safe(String message, String fallback) {
        return message == null || message.isBlank() ? fallback : message;
    }

    public record ApiError(String error, String message) {
    }
}
