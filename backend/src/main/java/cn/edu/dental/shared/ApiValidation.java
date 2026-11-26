package cn.edu.dental.shared;

import java.util.UUID;

public final class ApiValidation {
    private ApiValidation() {}
    public static UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
            throw ApiException.invalid("标识必须为 UUID");
        }
        return UUID.fromString(value);
    }
    public static String text(String value, int min, int max) {
        if (value == null) throw ApiException.invalid("缺少必填文字");
        value = value.strip();
        int length = value.codePointCount(0, value.length());
        if (length < min || length > max) throw ApiException.invalid("文字长度不符合要求");
        return value;
    }
    public static void version(long expected, long actual) {
        if (expected < 0 || expected != actual) throw ApiException.conflict("记录已更新，请刷新后再操作");
    }
}
