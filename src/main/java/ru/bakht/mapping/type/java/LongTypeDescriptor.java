package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.math.BigInteger;

public class LongTypeDescriptor implements TypeDescriptor<Long> {

    @Override
    public Class<Long> getJavaType() {
        return Long.class;
    }

    @Override
    public Long wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Long longValue) {
            return longValue;
        }
        if (value instanceof BigDecimal decimalValue) {
            return decimalValue.longValueExact();
        }
        if (value instanceof BigInteger bigIntegerValue) {
            return bigIntegerValue.longValueExact();
        }
        if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).longValue();
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to Long"
        );
    }
}
