package com.github.joselopezz02.gateway.logging;

public record SystemLogModel(LogLevel level,
                             LogReason reason,
                             String source,
                             String message,
                             String exceptionType,
                             String stackTrace) {


    public SystemLogModel(LogLevel level,
                          LogReason reason,
                          String source,
                          String message){

        this(level,reason,source,message,null, null);

    }
}
