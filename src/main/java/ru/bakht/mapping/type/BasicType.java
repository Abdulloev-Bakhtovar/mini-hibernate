package ru.bakht.mapping.type;

import ru.bakht.mapping.type.java.TypeDescriptor;
import ru.bakht.mapping.type.jdbc.JdbcType;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;

public class BasicType<T, J> {

    private final TypeDescriptor<T> javaType;
    private final JdbcType<J> jdbcType;
    private final BasicValueConverter<T, J> converter;

    public BasicType(TypeDescriptor<T> javaType, JdbcType<J> jdbcType, BasicValueConverter<T, J> converter) {
        Objects.requireNonNull(javaType);
        Objects.requireNonNull(jdbcType);
        Objects.requireNonNull(converter);
        this.javaType = javaType;
        this.jdbcType = jdbcType;
        this.converter = converter;
    }

    public T extract(ResultSet rs, String columnName) throws SQLException {
        J value = jdbcType.extract(rs, columnName);
        return converter.toDomainValue(value);
    }

    public TypeDescriptor<T> getJavaType() {
        return javaType;
    }

    public JdbcType<?> getJdbcType() {
        return jdbcType;
    }

}
