package ru.bakht.mapping.type.java;

import java.sql.Date;
import java.time.LocalDate;

public class LocalDateTypeDescriptor implements TypeDescriptor<LocalDate> {

    @Override
    public Class<LocalDate> getJavaType() {
        return LocalDate.class;
    }

    @Override
    public LocalDate wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate localDate) {
            return localDate;
        }
        if (value instanceof Date sqlDate) {
            return sqlDate.toLocalDate();
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to LocalDate"
        );
    }
}
