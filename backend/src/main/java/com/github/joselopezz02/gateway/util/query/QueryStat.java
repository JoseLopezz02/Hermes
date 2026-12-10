package com.github.joselopezz02.gateway.util.query;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class QueryStat {
    int count = 0;
    final Set<String> origins = new LinkedHashSet<>();

    public int getCount() {
        return count;
    }

    public Set<String> getOrigins() {
        return Collections.unmodifiableSet(origins);
    }
}
