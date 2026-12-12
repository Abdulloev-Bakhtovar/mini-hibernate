package ru.bakht.jdbc;

import ru.bakht.mapping.NamingStrategy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class EntityMetadata<T> {

    private final Class<T> type;
    private final String tableName;
    private final Constructor<T> constructor;
    private final List<FieldMetadata> fields;
    private final FieldMetadata idField;

    public EntityMetadata(Class<T> type, NamingStrategy namingStrategy) {
        System.out.println("Попытка создания нового EntityMetadata для " + type.getSimpleName());

        this.type = type;
        try {
            this.constructor = type.getDeclaredConstructor();
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("No default constructor found for " + type.getName(), e);
        }

        this.constructor.setAccessible(true);
        this.tableName = namingStrategy.toTableName(type.getSimpleName());
        this.fields = new ArrayList<>();

        this.idField = addFields(type, namingStrategy);
    }

    public String getTableName() {
        return tableName;
    }

    public Class<T> getType() {
        return type;
    }

    public List<FieldMetadata> getFields() {
        return List.copyOf(fields);
    }

    public Constructor<T> getConstructor() {
        return constructor;
    }

    public FieldMetadata getPrimaryKey() {
        return idField;
    }

    private FieldMetadata addFields(Class<?> entityClass, NamingStrategy namingStrategy) {
        Objects.requireNonNull(entityClass);
        List<Class<?>> hierarchy = new ArrayList<>();
        Class<?> current = entityClass;
        while (current != null && current != Object.class) {
            hierarchy.add(current);
            current = current.getSuperclass();
        }

        FieldMetadata primaryKey = null;

        for (Class<?> clazz : hierarchy.reversed()) {
            for (Field field : clazz.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())
                        || field.isSynthetic()
                        || Modifier.isTransient(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);

                FieldMetadata fieldMetadata = new FieldMetadata(
                        field.getName(),
                        namingStrategy.toColumnName(field.getName()),
                        field.getType(),
                        field
                );

                fields.add(fieldMetadata);

                if ("id".equalsIgnoreCase(field.getName())) {
                    if (primaryKey != null) {
                        throw new IllegalStateException(
                                "Entity " + entityClass.getName() + " has multiple primary key fields");
                    }
                    primaryKey = fieldMetadata;
                }
            }
        }

        if (primaryKey == null) {
            throw new IllegalStateException(
                    "Primary key field 'id' not found in entity " + entityClass.getName());
        }
        return primaryKey;
    }
}
