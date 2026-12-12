package ru.bakht.mapping.type.java;

/**
 * Converts a raw JDBC value into the corresponding Java type.
 */
public interface TypeDescriptor<T, J> {

    Class<T> getJavaType();

    T wrap(J value);

    J unwrap(T value);
}
