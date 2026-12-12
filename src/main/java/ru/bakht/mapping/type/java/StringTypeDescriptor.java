package ru.bakht.mapping.type.java;

public class StringTypeDescriptor implements TypeDescriptor<String, String> {

    @Override
    public Class<String> getJavaType() {
        return String.class;
    }

    @Override
    public String wrap(String value) {
        return value;
    }

    @Override
    public String unwrap(String value) {
        return value;
    }
}
