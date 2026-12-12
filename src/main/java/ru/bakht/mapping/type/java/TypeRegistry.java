package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

public class TypeRegistry {

    private final Map<Class<?>, TypeDescriptor<?, ?>> descriptors;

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

    public TypeDescriptor<?, ?> get(Class<?> javaType) {
        TypeDescriptor<?, ?> descriptor = descriptors.get(javaType);
        if (descriptor != null) {
            return descriptor;
        }
        if (javaType.isPrimitive()) {
            return get(TypeWrapper.wrap(javaType));
        }
        if (javaType.isEnum()) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            TypeDescriptor<?, ?> enumDescriptor = new EnumTypeDescriptor(javaType);
            descriptors.put(javaType, enumDescriptor);
            return enumDescriptor;
        }
        throw new IllegalArgumentException("Нет TypeDescriptor для " + javaType);
    }
}
