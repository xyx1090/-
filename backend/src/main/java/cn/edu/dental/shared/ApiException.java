package cn.edu.dental.shared;

public final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    public ApiException(int status, String code, String message) { super(message); this.status = status; this.code = code; }
    public int status() { return status; }
    public String code() { return code; }
    public static ApiException invalid(String message) { return new ApiException(422, "INVALID_INPUT", message); }
    public static ApiException unauthorized() { return new ApiException(401, "UNAUTHENTICATED", "请重新登录"); }
    public static ApiException forbidden() { return new ApiException(403, "FORBIDDEN", "无权执行此操作"); }
    public static ApiException missing() { return new ApiException(404, "NOT_FOUND", "记录不存在或无法访问"); }
    public static ApiException conflict(String message) { return new ApiException(409, "VERSION_CONFLICT", message); }
}
