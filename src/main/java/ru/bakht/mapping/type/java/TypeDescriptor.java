package ru.bakht.mapping.type.java;

/**
 * Converts a raw JDBC value into the corresponding Java type.
 */
public interface TypeDescriptor<T> {

    Class<T> getJavaType();

    T wrap(Object value);
}
