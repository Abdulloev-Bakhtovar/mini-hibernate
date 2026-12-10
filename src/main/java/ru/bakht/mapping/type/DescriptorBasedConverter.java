package ru.bakht.mapping.type;

import ru.bakht.mapping.type.java.TypeDescriptor;

public class DescriptorBasedConverter<T, J> implements BasicValueConverter<T, J> {

    private final TypeDescriptor<T> javaType;

    public DescriptorBasedConverter(TypeDescriptor<T> javaType) {
        this.javaType = javaType;
    }

    @Override
    public T toDomainValue(J value) {
        return javaType.wrap(value);
    }
}
