package ru.bakht.mapping;

import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.FieldMetadata;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.sql.ResultSet;
import java.sql.SQLException;

public class MetadataRowMapper<T> implements RowMapper<T> {

    private final EntityMetadata<T> entityMetadata;

    public MetadataRowMapper(EntityMetadata<T> entityMetadata) {
        this.entityMetadata = entityMetadata;
    }

    //@SuppressWarnings("unchecked")
    @Override
    public T mapRow(ResultSet resultSet) throws SQLException {
        T obj;
        try {
            obj = entityMetadata.getConstructor().newInstance();
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }
        for (FieldMetadata fm : entityMetadata.getFields()) {
            if (Modifier.isStatic(fm.getField().getModifiers()) // todo улучшит потом
                    || fm.getField().isSynthetic() || Modifier.isTransient(fm.getField().getModifiers())) {
                System.out.println("Field " + fm.getField().getName() + " is marked as static/synthetic");
                continue;
            }
            try {
                fm.getField().set(obj, resultSet.getObject(fm.getColumnName()));
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }

        return obj;
    }
}
