package ru.bakht.mapping.type.java;

public class BooleanTypeDescriptor implements TypeDescriptor<Boolean> {

    @Override
    public Class<Boolean> getJavaType() {
        return Boolean.class;
    }

    @Override
    public Boolean wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        if (value instanceof Number numberValue) {
            int numericValue = numberValue.intValue();
            if (numericValue == 0) {
                return false;
            }
            if (numericValue == 1) {
                return true;
            }
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to Boolean"
        );
    }
}
