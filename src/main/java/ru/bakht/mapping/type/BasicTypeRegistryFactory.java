package ru.bakht.mapping.type;

import ru.bakht.mapping.type.java.IntegerTypeDescriptor;
import ru.bakht.mapping.type.java.LocalDateTypeDescriptor;
import ru.bakht.mapping.type.java.LongTypeDescriptor;
import ru.bakht.mapping.type.java.StringTypeDescriptor;
import ru.bakht.mapping.type.java.TypeDescriptor;
import ru.bakht.mapping.type.jdbc.IntegerJdbcType;
import ru.bakht.mapping.type.jdbc.JdbcType;
import ru.bakht.mapping.type.jdbc.LocalDateJdbcType;
import ru.bakht.mapping.type.jdbc.LongJdbcType;
import ru.bakht.mapping.type.jdbc.StringJdbcType;

import java.time.LocalDate;

public class BasicTypeRegistryFactory {

    private final BasicTypeRegistry registry;

    public BasicTypeRegistryFactory() {
        this.registry = new BasicTypeRegistry();
        registerBasicTypes();
    }

    public BasicTypeRegistry getRegistry() {
        return registry;
    }

    public void registerBasicTypes() {
        TypeDescriptor<Integer> integerTypeDescriptor = new IntegerTypeDescriptor();
        JdbcType<Integer> jdbcTypeDescriptor = new IntegerJdbcType();
        BasicType<Integer, Integer> integerBasicType =
                new BasicType<>(
                        integerTypeDescriptor,
                        jdbcTypeDescriptor,
                        new DescriptorBasedConverter<>(integerTypeDescriptor)
                );
        registry.register(Integer.class, integerBasicType);

        TypeDescriptor<Long> longTypeDescriptor = new LongTypeDescriptor();
        JdbcType<Long> longJdbcType = new LongJdbcType();
        BasicType<Long, Long> longBasicType = new BasicType<>(
                longTypeDescriptor,
                longJdbcType,
                new DescriptorBasedConverter<>(longTypeDescriptor)
        );
        registry.register(Long.class, longBasicType);

        TypeDescriptor<String> stringTypeDescriptor = new StringTypeDescriptor();
        JdbcType<String> stringJdbcType = new StringJdbcType();
        BasicType<String, String> stringBasicType = new BasicType<>(
                stringTypeDescriptor,
                stringJdbcType,
                new DescriptorBasedConverter<>(stringTypeDescriptor)
        );
        registry.register(String.class, stringBasicType);

        TypeDescriptor<LocalDate> localDateTypeDescriptor = new LocalDateTypeDescriptor();
        JdbcType<java.sql.Date> localDateJdbcType = new LocalDateJdbcType();
        BasicType<LocalDate, java.sql.Date> localDateBasicType = new BasicType<>(
                localDateTypeDescriptor,
                localDateJdbcType,
                new DescriptorBasedConverter<>(localDateTypeDescriptor)
        );
        registry.register(LocalDate.class, localDateBasicType);
    }
}
