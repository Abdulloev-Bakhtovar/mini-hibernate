package ru.bakht.mapping.type.java;

import java.sql.Timestamp;
import java.time.LocalDateTime;

public class LocalDateTimeTypeDescriptor implements TypeDescriptor<LocalDateTime> {

    @Override
    public Class<LocalDateTime> getJavaType() {
        return LocalDateTime.class;
    }

    @Override
    public LocalDateTime wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to LocalDateTime"
        );
    }
}
