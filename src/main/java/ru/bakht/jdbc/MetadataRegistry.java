package ru.bakht.jdbc;

import ru.bakht.mapping.NamingStrategy;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MetadataRegistry {

    private final Map<Class<?>, EntityMetadata<?>> metadataMap = new ConcurrentHashMap<>();
    private final NamingStrategy namingStrategy;

    public MetadataRegistry(NamingStrategy namingStrategy) {
        this.namingStrategy = namingStrategy;
    }

    @SuppressWarnings("unchecked")
    public <T> EntityMetadata<T> get(Class<T> clazz) {
        return (EntityMetadata<T>) metadataMap.computeIfAbsent(
                clazz,
                type -> new EntityMetadata<>(type, namingStrategy)
        );
    }
}
