package ru.bakht.mapping.type;

import ru.bakht.mapping.type.java.TypeDescriptor;
import ru.bakht.mapping.type.jdbc.JdbcType;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;

public class BasicType<T, J> {

    private final TypeDescriptor<T, J> javaType;
    private final JdbcType<J> jdbcType;
    private final BasicValueConverter<T, J> converter;

    public BasicType(TypeDescriptor<T, J> javaType, JdbcType<J> jdbcType, BasicValueConverter<T, J> converter) {
        this.javaType = Objects.requireNonNull(javaType);
        this.jdbcType = Objects.requireNonNull(jdbcType);
        this.converter = Objects.requireNonNull(converter);
    }

    public T extract(ResultSet rs, String columnName) throws SQLException {
        J value = jdbcType.extract(rs, columnName);
        return converter.toDomainValue(value);
    }

    public void bind(PreparedStatement statement, int index, T value) throws SQLException {
        J relationalValue = converter.toRelationalValue(value);
        jdbcType.bind(statement, index, relationalValue);
    }

    public void bindValue(PreparedStatement statement, int index, Object value) throws SQLException {
        if (value != null && !javaType.getJavaType().isInstance(value)) {
            throw new IllegalArgumentException(
                    "Expected " + javaType.getJavaType().getName()
                            + ", but got " + value.getClass().getName()
            );
        }

        @SuppressWarnings("unchecked")
        T typedValue = (T) value;

        bind(statement, index, typedValue);
    }

public TypeDescriptor<T, J> getJavaType() {
        return javaType;
    }

    public JdbcType<?> getJdbcType() {
        return jdbcType;
    }

}
