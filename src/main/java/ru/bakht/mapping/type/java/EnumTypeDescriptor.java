package ru.bakht.mapping.type.java;

public class EnumTypeDescriptor<E extends Enum<E>> implements TypeDescriptor<E> {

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
    public E wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (javaType.isInstance(value)) {
            return javaType.cast(value);
        }
        if (value instanceof String stringValue) {
            try {
                return Enum.valueOf(javaType, stringValue);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Unknown enum constant '" + stringValue + "' for " + javaType.getName(),
                        e
                );
            }
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to " + javaType.getName()
        );
    }
}
