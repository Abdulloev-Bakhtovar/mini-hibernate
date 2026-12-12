package ru.bakht.mapping.type.java;

import java.sql.Timestamp;
import java.time.LocalDateTime;

public class LocalDateTimeTypeDescriptor implements TypeDescriptor<LocalDateTime, java.sql.Timestamp> {

    @Override
    public Class<LocalDateTime> getJavaType() {
        return LocalDateTime.class;
    }

    @Override
    public LocalDateTime wrap(Timestamp value) {
        return value == null ? null : value.toLocalDateTime();
    }

    @Override
    public Timestamp unwrap(LocalDateTime value) {
        return value == null ? null : Timestamp.valueOf(value);
    }
}
