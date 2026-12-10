package com.github.joselopezz02.gateway.exception;

import java.util.List;

public class MessageListException extends RuntimeException {
    private final List<String> messages;

    public MessageListException(List<String> messages) {
        super("Request validation failed");
        this.messages = List.copyOf(messages);
    }

    public List<String> messages() {
        return messages;
    }
}