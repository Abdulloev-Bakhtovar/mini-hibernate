package ru.bakht.mapping.type.java;

public class BooleanTypeDescriptor implements TypeDescriptor<Boolean, Boolean> {

    @Override
    public Class<Boolean> getJavaType() {
        return Boolean.class;
    }

    @Override
    public Boolean wrap(Boolean value) {
        return value;
    }

    @Override
    public Boolean unwrap(Boolean value) {
        return value;
    }
}
