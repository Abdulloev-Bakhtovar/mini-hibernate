package ru.bakht.jdbc;

import java.lang.reflect.Field;

public class FieldMetadata {
    private final String fieldName;
    private final String columnName;
    private final Class<?> type;
    private final Field field;

    public FieldMetadata(String fieldName, String columnName, Class<?> type, Field field) {
        this.fieldName = fieldName;
        this.columnName = columnName;
        this.type = type;
        this.field = field;
    }

    public String getFieldName() {
        return fieldName;
    }

    public String getColumnName() {
        return columnName;
    }

    public Class<?> getType() {
        return type;
    }

    public Field getField() {
        return field;
    }
}
