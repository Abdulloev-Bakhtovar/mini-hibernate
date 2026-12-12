package ru.bakht.mapping.type;

import ru.bakht.mapping.type.java.BigDecimalTypeDescriptor;
import ru.bakht.mapping.type.java.BooleanTypeDescriptor;
import ru.bakht.mapping.type.java.EnumTypeDescriptor;
import ru.bakht.mapping.type.java.IntegerTypeDescriptor;
import ru.bakht.mapping.type.java.LocalDateTypeDescriptor;
import ru.bakht.mapping.type.java.LongTypeDescriptor;
import ru.bakht.mapping.type.java.StringTypeDescriptor;
import ru.bakht.mapping.type.java.TypeDescriptor;
import ru.bakht.mapping.type.jdbc.BigDecimalJdbcType;
import ru.bakht.mapping.type.jdbc.BooleanJdbcType;
import ru.bakht.mapping.type.jdbc.EnumJdbcType;
import ru.bakht.mapping.type.jdbc.IntegerJdbcType;
import ru.bakht.mapping.type.jdbc.JdbcType;
import ru.bakht.mapping.type.jdbc.LocalDateJdbcType;
import ru.bakht.mapping.type.jdbc.LongJdbcType;
import ru.bakht.mapping.type.jdbc.StringJdbcType;

import java.math.BigDecimal;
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
        TypeDescriptor<Integer, Integer> integerTypeDescriptor = new IntegerTypeDescriptor();
        JdbcType<Integer> jdbcTypeDescriptor = new IntegerJdbcType();
        BasicType<Integer, Integer> integerBasicType =
                new BasicType<>(
                        integerTypeDescriptor,
                        jdbcTypeDescriptor,
                        new DescriptorBasedConverter<>(integerTypeDescriptor)
                );
        registry.register(Integer.class, integerBasicType);

        TypeDescriptor<Long, Long> longTypeDescriptor = new LongTypeDescriptor();
        JdbcType<Long> longJdbcType = new LongJdbcType();
        BasicType<Long, Long> longBasicType = new BasicType<>(
                longTypeDescriptor,
                longJdbcType,
                new DescriptorBasedConverter<>(longTypeDescriptor)
        );
        registry.register(Long.class, longBasicType);

        TypeDescriptor<String, String> stringTypeDescriptor = new StringTypeDescriptor();
        JdbcType<String> stringJdbcType = new StringJdbcType();
        BasicType<String, String> stringBasicType = new BasicType<>(
                stringTypeDescriptor,
                stringJdbcType,
                new DescriptorBasedConverter<>(stringTypeDescriptor)
        );
        registry.register(String.class, stringBasicType);

        TypeDescriptor<LocalDate, java.sql.Date> localDateTypeDescriptor = new LocalDateTypeDescriptor();
        JdbcType<java.sql.Date> localDateJdbcType = new LocalDateJdbcType();
        BasicType<LocalDate, java.sql.Date> localDateBasicType = new BasicType<>(
                localDateTypeDescriptor,
                localDateJdbcType,
                new DescriptorBasedConverter<>(localDateTypeDescriptor)
        );
        registry.register(LocalDate.class, localDateBasicType);

        TypeDescriptor<BigDecimal, BigDecimal> bigDecimalTypeDescriptor = new BigDecimalTypeDescriptor();
        JdbcType<BigDecimal> bigDecimalJdbcType = new BigDecimalJdbcType();
        BasicType<BigDecimal, BigDecimal> bigDecimalBasicType = new BasicType<>(
                bigDecimalTypeDescriptor,
                bigDecimalJdbcType,
                new DescriptorBasedConverter<>(bigDecimalTypeDescriptor)
        );
        registry.register(BigDecimal.class, bigDecimalBasicType);

        TypeDescriptor<Boolean, Boolean> booleanTypeDescriptor = new BooleanTypeDescriptor();
        JdbcType<Boolean> booleanJdbcType = new BooleanJdbcType();
        BasicType<Boolean, Boolean> booleanBasicType = new BasicType<>(
                booleanTypeDescriptor,
                booleanJdbcType,
                new DescriptorBasedConverter<>(booleanTypeDescriptor)
        );
        registry.register(Boolean.class, booleanBasicType);
    }
}
