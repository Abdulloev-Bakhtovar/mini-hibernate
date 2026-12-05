package ru.bakht.mapping;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.sql.ResultSet;
import java.sql.SQLException;

public class ReflectiveRowMapper<T> implements RowMapper<T> {

    private final Class<T> clazz;
    private final NamingStrategy namingStrategy;

    public ReflectiveRowMapper(Class<T> clazz, NamingStrategy namingStrategy) {
        this.clazz = clazz;
        this.namingStrategy = namingStrategy;
    }

    public T mapRow(ResultSet rs) throws SQLException {
        Constructor<T> constructor;
        try {
            constructor = clazz.getDeclaredConstructor();
        } catch (NoSuchMethodException e) {
            throw new RuntimeException(e);
        }
        constructor.setAccessible(true);
        T obj;
        try {
            obj = constructor.newInstance();
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }

        for (Field field : clazz.getDeclaredFields()) {
            String columnName = namingStrategy.toColumnName(field.getName());
            Object value;
            try {
                value = rs.getObject(columnName);
            } catch (SQLException ex) {
                throw new SQLException(ex);
            }
            field.setAccessible(true);
            try {
                field.set(obj, value);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
        return obj;
    }
}
