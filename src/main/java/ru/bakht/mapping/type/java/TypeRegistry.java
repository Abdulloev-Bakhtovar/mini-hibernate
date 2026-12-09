package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

public class TypeRegistry {

    private final Map<Class<?>, TypeDescriptor<?>> descriptors;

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

    public TypeRegistry() {
        descriptors = new HashMap<>();
        descriptors.put(BigDecimal.class, new BigDecimalTypeDescriptor());
        descriptors.put(Integer.class, new IntegerTypeDescriptor());
        descriptors.put(String.class, new StringTypeDescriptor());
        descriptors.put(Boolean.class, new BooleanTypeDescriptor());
        descriptors.put(LocalDate.class, new LocalDateTypeDescriptor());
        descriptors.put(LocalDateTime.class, new LocalDateTimeTypeDescriptor());
        descriptors.put(Long.class, new LongTypeDescriptor());
    }

    public TypeDescriptor<?> get(Class<?> javaType) {
        TypeDescriptor<?> descriptor = descriptors.get(javaType);
        if (descriptor != null) {
            return descriptor;
        }
        if (javaType.isPrimitive()) {
            Class<?> wrapper = PRIMITIVE_TO_WRAPPER.get(javaType);
            if (wrapper == null) {
                throw new IllegalArgumentException("Unsupported primitive: " + javaType);
            }
            return get(wrapper);
        }
        if (javaType.isEnum()) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            TypeDescriptor<?> enumDescriptor = new EnumTypeDescriptor(javaType);
            descriptors.put(javaType, enumDescriptor);
            return enumDescriptor;
        }
        throw new IllegalArgumentException("Нет TypeDescriptor для " + javaType);
    }
}
