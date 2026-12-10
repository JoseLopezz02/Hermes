package com.github.joselopezz02.gateway.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.FormattingTuple;
import org.slf4j.helpers.MessageFormatter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Single entry point for warnings and errors: prints the line to stdout exactly
 * as SLF4J would, then stores it in {@code system_log}.
 * Call sites keep the SLF4J shape they already had - {@code "type={} to={}"}
 * placeholders, a trailing throwable - so replacing {@code logger.error(...)}
 * with {@code systemLogService.error(reason, Foo.class, ...)} is a drop-in swap:
 *
 * <pre>{@code
 * systemLogService.error(LogReason.QUEUE_EMAIL, EmailPublisher.class,
 *         "Dead-lettered email type={} to={}", type, to, ex);
 * }</pre>
 *
 * Persisting is best effort. If the store itself fails the caller never finds
 * out - a logging call must not be the thing that breaks a request.
 */
@Service
public class SystemLogService {


    //// Important this class is just temporary copied from liftsync

    @Transactional()
    public void error() {
        //record(LogLevel.ERROR, reason, source, messagePattern, args);
    }

   /* private static final Logger fallbackLogger = LoggerFactory.getLogger(SystemLogService.class);

    private static final int MAX_SOURCE_LENGTH = 150;
    private static final int MAX_MESSAGE_LENGTH = 1000;
    private static final int MAX_EXCEPTION_TYPE_LENGTH = 255;

    /** Column is TEXT (65 535 bytes); 10k chars stays under it even at 4 bytes per char. */
    /*private static final int MAX_STACK_TRACE_LENGTH = 10_000;

    private static final String TRUNCATION_SUFFIX = "...";
    private static final String EMPTY_MESSAGE = "(no message)";

    private final SystemLogWriter systemLogWriter;

    public SystemLogService(SystemLogWriter systemLogWriter) {
        this.systemLogWriter = systemLogWriter;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void warn(LogReason reason, Class<?> source, String messagePattern, Object... args) {
        record(LogLevel.WARN, reason, source, messagePattern, args);
    }


    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void error(LogReason reason, Class<?> source, String messagePattern, Object... args) {
        record(LogLevel.ERROR, reason, source, messagePattern, args);
    }

    private void record(LogLevel level, LogReason reason, Class<?> source, String messagePattern, Object... args) {
        FormattingTuple formatted = MessageFormatter.arrayFormat(messagePattern, args);
        String message = formatted.getMessage() != null ? formatted.getMessage() : EMPTY_MESSAGE;
        Throwable throwable = formatted.getThrowable();

        print(level, source, message, throwable);
        persist(level, reason, source, message, throwable);
    }

    /**
     * Logs under the caller's own class rather than this one, so stdout still reads
     * the way it did before these calls were routed through here. SLF4J caches
     * logger instances per name, so the lookup is cheap.
     */
   /* private void print(LogLevel level, Class<?> source, String message, Throwable throwable) {
        Logger logger = LoggerFactory.getLogger(source);

        if (level == LogLevel.WARN) {
            logger.warn(message, throwable);
            return;
        }

        logger.error(message, throwable);
    }


    private void persist(LogLevel level, LogReason reason, Class<?> source, String message, Throwable throwable) {
        try {

            SystemLog systemLog = new SystemLog();
            systemLog.setLogLevel(level);
            systemLog.setReason(reason);
            systemLog.setSource(truncate(source.getSimpleName(), MAX_SOURCE_LENGTH));
            systemLog.setMessage(truncate(message, MAX_MESSAGE_LENGTH));

            if (throwable != null) {
                systemLog.setExceptionType(truncate(throwable.getClass().getName(), MAX_EXCEPTION_TYPE_LENGTH));
                systemLog.setStackTrace(truncate(stackTraceOf(throwable), MAX_STACK_TRACE_LENGTH));
            }

            systemLogWriter.write(systemLog);

        } catch (Exception ex) {
            // The DB is the thing that just failed (or the row was rejected). The line
            // already reached stdout above, and routing this through persist() again
            // would only reproduce the same failure, so stop here.
            fallbackLogger.error("Could not persist system log reason={} source={}", reason, source.getSimpleName(), ex);
        }
    }

    private String stackTraceOf(Throwable throwable) {
        StringWriter stringWriter = new StringWriter();
        throwable.printStackTrace(new PrintWriter(stringWriter));
        return stringWriter.toString();
    }


    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }

        return value.substring(0, maxLength - TRUNCATION_SUFFIX.length()) + TRUNCATION_SUFFIX;
    } */
}

