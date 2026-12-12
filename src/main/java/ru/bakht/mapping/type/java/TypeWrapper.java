package ru.bakht.mapping.type.java;

import java.util.Map;

public class TypeWrapper {

    private static final Map<Class<?>, Class<?>> PRIMITIVE_TO_WRAPPER = Map.of(
            int.class, Integer.class,
            long.class, Long.class,
            short.class, Short.class,
            byte.class, Byte.class,
            char.class, Character.class,
            boolean.class, Boolean.class,
            float.class, Float.class,
            double.class, Double.class
    );

    public static Class<?> wrap(Class<?> clazz) {
        Class<?> wrapper = PRIMITIVE_TO_WRAPPER.get(clazz);
        if (wrapper == null) {
            throw new IllegalArgumentException("Unsupported primitive: " + clazz);
        }
        return wrapper;
    }
}
