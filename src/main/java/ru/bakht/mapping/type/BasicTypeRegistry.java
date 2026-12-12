package ru.bakht.mapping.type;

import ru.bakht.mapping.type.java.EnumTypeDescriptor;
import ru.bakht.mapping.type.java.TypeDescriptor;
import ru.bakht.mapping.type.java.TypeWrapper;
import ru.bakht.mapping.type.jdbc.EnumJdbcType;
import ru.bakht.mapping.type.jdbc.JdbcType;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class BasicTypeRegistry {

    private final Map<Class<?>, BasicType<?, ?>> basicTypeMap = new ConcurrentHashMap<>();

    public BasicType<?, ?> get(Class<?> clazz) {
        Objects.requireNonNull(clazz, "Class must not be null");
        BasicType<?, ?> type = basicTypeMap.get(clazz);
        if (type != null) {
            return type;
        }
        if (clazz.isEnum()) {
            return basicTypeMap.computeIfAbsent(clazz, this::createEnumBasicType);
        }
        if (clazz.isPrimitive()) {
            return get(TypeWrapper.wrap(clazz));
        }
        throw new IllegalArgumentException("BasicType for class " + clazz.getName() + " not found");
    }

    public <T, J> void register(Class<T> javaClass, BasicType<T, J> basicType) {
        BasicType<?, ?> existing = basicTypeMap.putIfAbsent(javaClass, basicType);
        if (existing != null) {
            throw new IllegalStateException("BasicType for class " + javaClass.getName() + " already registered");
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private BasicType<?, ?> createEnumBasicType(Class<?> enumClass) {
        TypeDescriptor<? extends Enum, String> td = new EnumTypeDescriptor(enumClass);
        JdbcType<String> jdbcType = new EnumJdbcType();
        return new BasicType(td, jdbcType, new DescriptorBasedConverter(td));
    }
}