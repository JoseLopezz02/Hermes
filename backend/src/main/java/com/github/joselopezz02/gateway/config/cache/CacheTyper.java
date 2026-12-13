package com.github.joselopezz02.gateway.config.cache;

import tools.jackson.databind.JavaType;
import tools.jackson.databind.type.TypeFactory;

import java.util.List;
import java.util.Map;

public record CacheTyper<T>(String name, JavaType javaType) {

    private static final TypeFactory TF = TypeFactory.createDefaultInstance();

    public static <T> CacheTyper<T> of(String name, Class<T> type) {
        return new CacheTyper<>(name, TF.constructType(type));
    }

    public static <E> CacheTyper<List<E>> ofList(String name, Class<E> elementType) {
        return new CacheTyper<>(name, TF.constructParametricType(List.class, elementType));
    }

    public static <K, V> CacheTyper<Map<K, V>> ofMap(String name, Class<K> keyType, Class<V> valueType) {
        return new CacheTyper<>(name, TF.constructParametricType(Map.class, keyType, valueType));
    }
}
