/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.error;

import java.time.format.DateTimeParseException;
import java.util.List;

import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.NotSupportedException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.debezium.platform.domain.vault.CredentialsNotReadException;

public class GlobalExceptionMapper {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionMapper.class);

    private static final java.util.regex.Pattern UNIQUE_CONSTRAINT_PATTERN = java.util.regex.Pattern.compile(
            "([a-zA-Z0-9]+)_name_key",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    @ServerExceptionMapper(WebApplicationException.class)
    public Response mapWebApplicationException(WebApplicationException ex) {

        LOGGER.error("Error while processing request", ex);

        int status = ex.getResponse().getStatus();
        return Response.status(status)
                .entity(new ErrorResponse(ex.getMessage(), List.of()))
                .build();
    }

    @ServerExceptionMapper(RuntimeException.class)
    public Response mapRuntimeException(RuntimeException ex) {

        LOGGER.error("Error while processing request", ex);
        // Try to unwrap unique constraint or validation exceptions
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException cve) {
                List<String> violations = cve.getConstraintViolations().stream()
                        .map(cv -> String.format(
                                "%s: %s [%s]",
                                cv.getPropertyPath(),
                                cv.getMessage(),
                                cv.getMessageTemplate()))
                        .toList();

                ErrorResponse response = new ErrorResponse("Validation failed", violations);
                return Response.status(Response.Status.BAD_REQUEST).entity(response).build();
            }
            if (cause instanceof org.hibernate.exception.ConstraintViolationException hce) {
                return mapHibernateConstraintViolationException(hce);
            }
            cause = cause.getCause();
        }

        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .entity(new ErrorResponse("An unexpected error happened", List.of(ex.getMessage())))
                .build();
    }

    @ServerExceptionMapper(org.hibernate.exception.ConstraintViolationException.class)
    public Response mapHibernateConstraintViolationException(org.hibernate.exception.ConstraintViolationException ex) {
        LOGGER.error("Constraint violation exception occurred", ex);

        String constraintName = ex.getConstraintName();
        String violation = ex.getKind() + " constraint violated" + (constraintName != null ? ": " + constraintName : "");

        if (ex.getKind() != ConstraintKind.UNIQUE) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(new ErrorResponse("Constraint violation", List.of(violation)))
                    .build();
        }

        // only a unique constraint on a name is a duplicate name
        String message = violation;

        if (constraintName != null) {
            java.util.regex.Matcher matcher = UNIQUE_CONSTRAINT_PATTERN.matcher(constraintName);

            if (matcher.find()) {
                String rawResource = matcher.group(1);
                String resource = rawResource.substring(0, 1).toUpperCase() + rawResource.substring(1).toLowerCase();
                message = String.format("%s with this name already exists", resource);
            }
        }

        return Response.status(Response.Status.CONFLICT)
                .entity(new ErrorResponse("Already exists", List.of(message)))
                .build();
    }

    /**
     * The credentials a connection refers to could not be read, so what was asked of the system
     * behind it was not tried. The reason is written for the person at the form and holds no
     * value; it goes where the other answers of this class put what is specific to one failure.
     * A conflict, not a server error: the request is right, and the state of the secret store
     * or of the platform's settings stands in its way.
     */
    @ServerExceptionMapper(CredentialsNotReadException.class)
    public Response mapCredentialsNotReadException(CredentialsNotReadException ex) {

        LOGGER.warn("Credentials not read: {}", ex.getMessage());

        return Response.status(Response.Status.CONFLICT)
                .entity(new ErrorResponse("The credentials of the connection were not read", List.of(ex.getMessage())))
                .build();
    }

    @ServerExceptionMapper(NotFoundException.class)
    public Response mapNotFoundException(NotFoundException ex) {

        LOGGER.error("Error while processing request", ex);

        return Response.status(Response.Status.NOT_FOUND)
                .entity(new ErrorResponse("resource not found", List.of(ex.getMessage())))
                .build();
    }

    @ServerExceptionMapper(NotSupportedException.class)
    public Response mapNotSupportedException(NotSupportedException ex) {

        LOGGER.error("Error while processing request", ex);

        return Response.status(Response.Status.BAD_REQUEST)
                .entity(new ErrorResponse("operation not supported", List.of(ex.getMessage())))
                .build();
    }

    @ServerExceptionMapper(jakarta.ws.rs.NotFoundException.class)
    public Response mapJaxRsNotFoundException(jakarta.ws.rs.NotFoundException ex) {

        if (hasCause(ex, DateTimeParseException.class)) {
            LOGGER.error("Error while processing request", ex);
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(new ErrorResponse("invalid timestamp format", List.of(ex.getCause().getMessage())))
                    .build();
        }

        return Response.status(Response.Status.NOT_FOUND)
                .entity(new ErrorResponse("resource not found", List.of(ex.getMessage())))
                .build();
    }

    @ServerExceptionMapper(IllegalArgumentException.class)
    public Response mapIllegalArgumentExceptionException(IllegalArgumentException ex) {

        LOGGER.error("Error while processing request", ex);

        return Response.status(Response.Status.BAD_REQUEST)
                .entity(new ErrorResponse("invalid argument", List.of(ex.getMessage())))
                .build();
    }

    private static boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
        Throwable cause = ex.getCause();
        while (cause != null) {
            if (type.isInstance(cause)) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    public record ErrorResponse(String error, List<String> details) {
        public ErrorResponse(String error) {
            this(error, List.of());
        }
    }
}
