package dev.specbuilder.api;

import dev.specbuilder.service.CodeNotReadyException;
import dev.specbuilder.service.PayloadInUseException;
import dev.specbuilder.validation.Duplicates;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Every error is an RFC 9457 problem. Validation problems carry "errors": [{field, message}];
 * a blocked payload delete carries "usages". Each carries the request id ("requestId"), and is logged: what was
 * refused at INFO, anything unexpected at ERROR with its stack trace.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ValidationException.class)
    ProblemDetail validation(ValidationException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The request has invalid values.");
        problem.setTitle("Validation failed");
        problem.setProperty("errors", e.errors());
        log.info("Refused, invalid values: {}", e.errors());
        return problem;
    }

    /** A save that looks like a copy of something already there: 409, with the look-alikes. */
    @ExceptionHandler(Duplicates.DuplicateException.class)
    ProblemDetail duplicate(Duplicates.DuplicateException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setTitle("Possible duplicate");
        log.info("Refused, looks like a duplicate: {}", e.getMessage());
        problem.setProperty("duplicates", e.duplicates());
        return problem;
    }

    /** Four-eyes approval doesn't allow this as asked: 409, with a code saying what to do instead. */
    @ExceptionHandler(dev.specbuilder.changes.ChangeConflict.class)
    ProblemDetail change(dev.specbuilder.changes.ChangeConflict e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setTitle("Needs approval");
        log.info("Refused by four-eyes approval ({}): {}", e.code(), e.getMessage());
        problem.setProperty("code", e.code());
        if (e.projectId() != null) problem.setProperty("projectId", e.projectId());
        if (e.changeId() != null) problem.setProperty("changeId", e.changeId());
        return problem;
    }

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problem.setTitle("Not found");
        log.info("Not found: {}", e.getMessage());
        return problem;
    }

    @ExceptionHandler(PayloadInUseException.class)
    ProblemDetail inUse(PayloadInUseException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setTitle("Payload in use");
        log.info("Refused, payload in use: {}", e.getMessage());
        problem.setProperty("usages", e.usages());
        return problem;
    }

    @ExceptionHandler(CodeNotReadyException.class)
    ProblemDetail codeNotReady(CodeNotReadyException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setTitle("Code not ready");
        log.info("Code not generated, {} problem(s): {}", e.problems().size(), e.getMessage());
        problem.setProperty("problems", e.problems());
        return problem;
    }

    /** A safety net: the services check uniqueness first, so this only fires on a race between two requests. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict(DataIntegrityViolationException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The change conflicts with existing data. Reload and try again.");
        problem.setTitle("Conflict");
        log.warn("Database conflict (two requests at once?): {}", e.getMostSpecificCause().getMessage());
        return problem;
    }

    /**
     * Anything unexpected: logged with its stack trace and the request id, and answered with a 500 that gives the id
     * as a reference. Spring Security's own refusals pass through, so they stay 401/403.
     */
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) throws Exception {
        if (e instanceof org.springframework.security.access.AccessDeniedException
                || e instanceof org.springframework.security.core.AuthenticationException
                || e instanceof org.springframework.web.ErrorResponse) {
            throw e;
        }
        log.error("Unexpected error: {}", e.toString(), e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Something went wrong on the server. Give an administrator the reference below: the log has the details.");
        problem.setTitle("Server error");
        return problem;
    }
}
