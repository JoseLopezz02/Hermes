package com.gateway.config;

import com.gateway.config.i18n.MessageResolver;
import com.gateway.payment.adapter.web.response.ErrorResponse;
import com.gateway.payment.adapter.web.response.MessageListResponse;
import com.gateway.exception.ApiException;
import com.gateway.exception.MessageListException;
import com.gateway.logging.SystemLogService;
import org.apache.catalina.connector.ClientAbortException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import com.gateway.exception.NotFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final MessageResolver messageResolver;
    private final SystemLogService systemLogService;

    public GlobalExceptionHandler(MessageResolver messageResolver, SystemLogService systemLogService) {
        this.messageResolver = messageResolver;
        this.systemLogService = systemLogService;
    }

    /**
     * Single entry point for every application exception. The HTTP status travels
     * with the exception ({@link ApiException#getStatus()}), so domain and semantic
     * exceptions (NotFoundException, ConflictException, BadRequestException, ...) are all
     * mapped here instead of needing one handler each.
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException ex) {
        return buildError(ex.getStatus(), ex.getMessage());
    }

    @ExceptionHandler(MessageListException.class)
    public ResponseEntity<MessageListResponse> handleMessageList(MessageListException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new MessageListResponse(ex.messages()));
    }


    /** A required header is missing, for example {@code Idempotency-Key}. */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(MissingRequestHeaderException ex) {
        return buildError(HttpStatus.BAD_REQUEST, messageResolver.getMessage("error.header.missing", ex.getHeaderName()));
    }

    /**
     * The body can't be read: broken JSON, or a number in it is missing. Don't return or log the
     * exception's text: it can repeat what was sent, even a card number.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return buildError(HttpStatus.BAD_REQUEST, messageResolver.getMessage("error.request.body.invalid"));
    }

    /**
     * Safety net for {@link ResponseStatusException}s raised by Spring itself
     * (application code now throws {@link ApiException} subclasses instead).
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleResponseStatus(ResponseStatusException ex) {
        String message = ex.getReason() != null ? ex.getReason() : "Request failed";
        return buildError(ex.getStatusCode(), message);
    }

    /**
     * Safety net for Spring JDBC {@link EmptyResultDataAccessException}s (e.g. raised by
     * {@code JdbcClient...single()} or {@code JdbcTemplate.queryForObject}). Application code
     * should prefer {@link NotFoundException}, but this guarantees a 404 instead of falling
     * through to the generic 500 catch-all.
     */
    @ExceptionHandler(EmptyResultDataAccessException.class)
    public ResponseEntity<ErrorResponse> handleEntityNotFound(EmptyResultDataAccessException ex) {
        return buildError(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /*@Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            @NonNull Exception ex,
            @Nullable Object body,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {

        ErrorDTO error = status.is5xxServerError()
                ? unexpectedError(ex)
                : new ErrorDTO(requestErrorMessage(ex, status));

        HttpHeaders responseHeaders = HttpHeaders.copyOf(headers);
        // Keep the JSON envelope even if content negotiation is what failed.
        responseHeaders.setContentType(MediaType.APPLICATION_JSON);
        return super.handleExceptionInternal(ex, error, responseHeaders, status, request);
    } */

    private String requestErrorMessage(Exception ex, HttpStatusCode status) {
        if (ex instanceof MissingServletRequestParameterException missing) {
            return messageResolver.getMessage("error.parameter.missing", missing.getParameterName());
        }
        if (ex instanceof HttpMessageNotReadableException) {
            return messageResolver.getMessage("error.request.body.invalid");
        }

        return messageResolver.getMessage(switch (HttpStatus.resolve(status.value())) {
            case NOT_FOUND -> "error.request.resource.notfound";
            case METHOD_NOT_ALLOWED -> "error.request.method.unsupported";
            case NOT_ACCEPTABLE -> "error.request.format.unsupported";
            case CONTENT_TOO_LARGE -> "error.request.upload.toolarge";
            case UNSUPPORTED_MEDIA_TYPE -> "error.request.type.unsupported";
            case null, default -> "error.request.invalid";
        });
    }

    /**
     * Everything that reaches here became a 500 the client cannot explain, so the
     * stack trace is stored rather than only printed. The request transaction has
     * already rolled back by now - the log row lands on its own one.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
        return ResponseEntity.internalServerError().body(unexpectedError(ex));
    }

    private ErrorResponse unexpectedError(Exception ex) {
        // temporary commented
        //systemLogService.error(LogReason.UNHANDLED_EXCEPTION, GlobalExceptionHandler.class, "Unhandled exception", ex);
        return new ErrorResponse(messageResolver.getMessage("error.internal"));
    }

    private ResponseEntity<ErrorResponse> buildError(HttpStatusCode status, String message) {
        return ResponseEntity.status(status)
                .body(new ErrorResponse(message));
    }

    @ExceptionHandler(ClientAbortException.class)
    public void handleClientAbort(ClientAbortException ex){
        log.debug("Client aborted the request: {}", ex.getMessage());
    }
}
