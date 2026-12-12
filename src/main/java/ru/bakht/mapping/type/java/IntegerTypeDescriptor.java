package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.math.BigInteger;

public class IntegerTypeDescriptor implements TypeDescriptor<Integer, Integer> {

    @Override
    public Class<Integer> getJavaType() {
        return Integer.class;
    }

    @Override
    public Integer wrap(Integer value) {
        return value;
    }

    @Override
    public Integer unwrap(Integer value) {
        return value;
    }
}
