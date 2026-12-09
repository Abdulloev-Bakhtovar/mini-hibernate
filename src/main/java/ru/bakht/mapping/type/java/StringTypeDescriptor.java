package ru.bakht.mapping.type.java;

public class StringTypeDescriptor implements TypeDescriptor<String> {

    @Override
    public Class<String> getJavaType() {
        return String.class;
    }

    @Override
    public String wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String stringValue) {
            return stringValue;
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to String"
        );
    }
}
