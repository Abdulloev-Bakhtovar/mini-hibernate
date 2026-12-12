package ru.bakht.mapping.type.java;

public class EnumTypeDescriptor<E extends Enum<E>> implements TypeDescriptor<E, String> {

    private final Class<E> javaType;

    public EnumTypeDescriptor(Class<E> javaType) {
        if (!javaType.isEnum()) {
            throw new IllegalArgumentException(
                    javaType.getName() + " is not an enum type"
            );
        }
        this.javaType = javaType;
    }

    @Override
    public Class<E> getJavaType() {
        return javaType;
    }

    @Override
    public E wrap(String value) {
        if (value == null) {
            return null;
        }
        return Enum.valueOf(javaType, value);
    }

    @Override
    public String unwrap(E value) {
        return value == null ? null : value.name();
    }
}
