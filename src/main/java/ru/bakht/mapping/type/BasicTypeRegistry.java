package ru.bakht.mapping.type;

import java.util.HashMap;
import java.util.Map;

public class BasicTypeRegistry {
    private final Map<Class<?>, BasicType<?, ?>> basicTypeMap = new HashMap<>();

    public BasicTypeRegistry() {}

    public BasicType<?, ?> get(Class<?> clazz) {
        BasicType<?, ?> type = basicTypeMap.get(clazz);
        if (type == null) {
            throw new IllegalArgumentException("BasicType for class " + clazz.getName() + " not found");
        }

        return type;
    }

    public <T, J> void register(Class<T> javaClass, BasicType<T, J> basicType) {
        BasicType<?, ?> existingType = basicTypeMap.putIfAbsent(javaClass, basicType);

        if (existingType != null) {
            throw new IllegalStateException("BasicType for class " + javaClass.getName() + " already registered");
        }
    }
}
