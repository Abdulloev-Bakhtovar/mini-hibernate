package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.math.BigInteger;

public class BigDecimalTypeDescriptor implements TypeDescriptor<BigDecimal, BigDecimal> {

    @Override
    public Class<BigDecimal> getJavaType() {
        return BigDecimal.class;
    }

    @Override
    public BigDecimal wrap(BigDecimal value) {
        return value;
    }

    @Override
    public BigDecimal unwrap(BigDecimal value) {
        return value;
    }
}
