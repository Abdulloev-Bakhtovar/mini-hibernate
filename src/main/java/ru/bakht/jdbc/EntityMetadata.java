package ru.bakht.jdbc;

import ru.bakht.mapping.NamingStrategy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

public class EntityMetadata<T> {
    private final Class<T> type;
    private final String tableName;
    private final Constructor<T> constructor;
    private final List<FieldMetadata> fields;

    public EntityMetadata(Class<T> type, NamingStrategy namingStrategy) {
        System.out.println("Попытка создание новый EntityMetadata для " + type.getSimpleName());
        this.type = type;
        try {
            this.constructor = type.getDeclaredConstructor();
        } catch (NoSuchMethodException e) {
            throw new RuntimeException(e);
        }

        this.constructor.setAccessible(true);
        this.tableName = namingStrategy.toTableName(type.getSimpleName());
        this.fields = new ArrayList<>();

        addFields(type, namingStrategy);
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

    private void addFields(Class<?> type, NamingStrategy namingStrategy) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())
                        || field.isSynthetic()
                        || Modifier.isTransient(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                fields.add(new FieldMetadata(
                        field.getName(),
                        namingStrategy.toColumnName(field.getName()),
                        field.getType(),
                        field
                ));
            }
            current = current.getSuperclass();
         }
    }
}
