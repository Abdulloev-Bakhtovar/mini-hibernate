package ru.bakht.mapping.type;

public interface BasicValueConverter<T, J> {
    T toDomainValue(J value);
}
