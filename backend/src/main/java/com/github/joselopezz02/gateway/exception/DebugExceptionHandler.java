package com.github.joselopezz02.gateway.exception;

import com.github.joselopezz02.gateway.util.Debug;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


@ControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DebugExceptionHandler {

    @ExceptionHandler(DebugException.class)
    @ResponseBody
    public ResponseEntity<String> handleDebug(DebugException ex) {
        return ResponseEntity
                .status(HttpStatus.valueOf(418))
                .header(Debug.DUMP_HEADER, "1")
                .contentType(MediaType.TEXT_PLAIN)
                .body(ex.getMessage());
    }
}
