package ru.bakht.mapping.type.java;

import java.sql.Date;
import java.time.LocalDate;

public class LocalDateTypeDescriptor implements TypeDescriptor<LocalDate, java.sql.Date> {

    @Override
    public Class<LocalDate> getJavaType() {
        return LocalDate.class;
    }

    @Override
    public LocalDate wrap(Date value) {
        return value == null ? null : value.toLocalDate();
    }

    @Override
    public java.sql.Date unwrap(LocalDate value) {
        return value == null ? null : Date.valueOf(value);
    }
}
