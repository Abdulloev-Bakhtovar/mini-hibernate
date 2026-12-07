package ru.bakht.jdbc;

import ru.bakht.mapping.NamingStrategy;

import java.util.HashMap;
import java.util.Map;

public class MetadataRegistry {

    @SuppressWarnings("rawtypes")
    private final Map<Class<?>, EntityMetadata> metadataMap;
    private final NamingStrategy namingStrategy;

    public MetadataRegistry(NamingStrategy namingStrategy) {
        this.namingStrategy = namingStrategy;
        this.metadataMap = new HashMap<>();
    }

    @SuppressWarnings("unchecked")
    public <T> EntityMetadata<T> get(Class<T> clazz) {
        if (metadataMap.containsKey(clazz)) {
            return metadataMap.get(clazz);
        }
        EntityMetadata<T> entityMetadata = new EntityMetadata<>(clazz, namingStrategy);
        metadataMap.put(clazz, entityMetadata);

        return entityMetadata;
    }
}
