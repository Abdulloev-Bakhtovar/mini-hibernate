package ru.bakht.mapping;

import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.FieldMetadata;
import ru.bakht.mapping.type.java.TypeDescriptor;
import ru.bakht.mapping.type.java.TypeRegistry;

import java.lang.reflect.InvocationTargetException;
import java.sql.ResultSet;
import java.sql.SQLException;

public class MetadataRowMapper<T> implements RowMapper<T> {

    private final EntityMetadata<T> entityMetadata;
    private final TypeRegistry registry;

    public MetadataRowMapper(EntityMetadata<T> entityMetadata, TypeRegistry registry) {
        this.entityMetadata = entityMetadata;
        this.registry = registry;
    }

    @Override
    public T mapRow(ResultSet resultSet) throws SQLException {
        T obj;
        try {
            obj = entityMetadata.getConstructor().newInstance();
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }
        for (FieldMetadata fm : entityMetadata.getFields()) {
            TypeDescriptor<?> typeDescriptor = registry.get(fm.getType());
            Object value =  resultSet.getObject(fm.getColumnName());
            try {
                fm.getField().set(obj, typeDescriptor.wrap(value));
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }

        return obj;
    }
}
