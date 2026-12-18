package ru.bakht.persistence;

public record EntityKey(Class<?> entityType, Object id) {
    public EntityKey {
        if (entityType == null) {
            throw new IllegalArgumentException("entityType must not be null");
        }
        if (id == null) {
            throw new IllegalArgumentException("id must not be null");
        }
    }
}
