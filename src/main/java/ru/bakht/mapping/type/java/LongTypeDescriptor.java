package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.math.BigInteger;

public class LongTypeDescriptor implements TypeDescriptor<Long, Long> {

    @Override
    public Class<Long> getJavaType() {
        return Long.class;
    }

    @Override
    public Long wrap(Long value) {
        return value;
    }

    @Override
    public Long unwrap(Long value) {
        return value;
    }
}
