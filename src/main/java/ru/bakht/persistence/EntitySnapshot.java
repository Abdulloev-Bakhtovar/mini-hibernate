package ru.bakht.persistence;

import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.FieldMetadata;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public class EntitySnapshot {

    private final Map<String, Object> values = new HashMap<>();

    public EntitySnapshot(Object entity, EntityMetadata<?> entityMetadata) {
        for (FieldMetadata field : entityMetadata.getFields()) {
            try {
                Object value = field.getField().get(entity);
                values.put(field.getFieldName(), value);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
    }

    public Object getValue(String fieldName) {
        return values.get(fieldName);
    }

    public boolean isDirty(Object entity, EntityMetadata<?> metadata) {
        for (FieldMetadata field : metadata.getFields()) {
            if (field == metadata.getPrimaryKey()) {
                continue;
            }
            Object currentValue;
            try {
                currentValue = field.getField().get(entity);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
            Object oldValue = values.get(field.getFieldName());
            if(!Objects.equals(currentValue, oldValue)) {
                return true;
            }
        }
        return false;
    }
}
