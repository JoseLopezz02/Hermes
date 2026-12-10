package com.github.joselopezz02.gateway.util.query;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class QueryTrace {
    final String label;
    final long startedAtNanos = System.nanoTime();
    long stoppedAtNanos;
    int total = 0;

    final Map<String, QueryStat> byStatement = new LinkedHashMap<>();

    QueryTrace(String label) {
        this.label = label;
    }

    public int getTotal() {
        return total;
    }

    /** Normalized statement text to its stats, in first-execution order. */
    public Map<String, QueryStat> getStatements() {
        return Collections.unmodifiableMap(byStatement);
    }
}
