package cn.edu.dental.shared;

import java.math.BigDecimal;

public final class Money {
    private static final BigDecimal MAX = new BigDecimal("9999999999.99");
    private Money() {}
    public static BigDecimal amount(String value) {
        if (value == null || !value.matches("(?:0|[1-9][0-9]{0,9})(?:\\.[0-9]{1,2})?")) {
            throw ApiException.invalid("金额必须为非负且最多两位小数");
        }
        return bounded(new BigDecimal(value));
    }
    public static BigDecimal bounded(BigDecimal value) {
        if (value == null || value.scale() > 2 || value.signum() < 0 || value.compareTo(MAX) > 0) {
            throw ApiException.invalid("金额超出允许范围");
        }
        return value.setScale(2);
    }
    public static BigDecimal positive(String value) {
        BigDecimal amount = amount(value);
        if (amount.signum() <= 0) throw ApiException.invalid("收退费金额必须大于零");
        return amount;
    }
}
