package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.math.BigInteger;

public class BigDecimalTypeDescriptor implements TypeDescriptor<BigDecimal> {

    @Override
    public Class<BigDecimal> getJavaType() {
        return BigDecimal.class;
    }

    @Override
    public BigDecimal wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimalValue) {
            return decimalValue;
        }
        if (value instanceof BigInteger bigIntegerValue) {
            return new BigDecimal(bigIntegerValue);
        }
        if (value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Float || value instanceof Double) {
            return new BigDecimal(value.toString());
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to BigDecimal"
        );
    }
}
