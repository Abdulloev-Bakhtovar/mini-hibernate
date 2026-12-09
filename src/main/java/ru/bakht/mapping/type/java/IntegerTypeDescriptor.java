package ru.bakht.mapping.type.java;

import java.math.BigDecimal;
import java.math.BigInteger;

public class IntegerTypeDescriptor implements TypeDescriptor<Integer> {

    @Override
    public Class<Integer> getJavaType() {
        return Integer.class;
    }

    @Override
    public Integer wrap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Integer integerValue) {
            return integerValue;
        }
        if (value instanceof BigDecimal decimalValue) {
            return decimalValue.intValueExact();
        }
        if (value instanceof BigInteger bigIntegerValue) {
            return bigIntegerValue.intValueExact();
        }
        if (value instanceof Long longValue) {
            if (longValue < Integer.MIN_VALUE || longValue > Integer.MAX_VALUE) {
                throw new ArithmeticException("Value is outside Integer range: " + longValue);
            }
            return longValue.intValue();
        }
        if (value instanceof Short || value instanceof Byte) {
            return ((Number) value).intValue();
        }

        throw new IllegalArgumentException(
                "Cannot convert " + value.getClass().getName() + " to Integer"
        );
    }
}
