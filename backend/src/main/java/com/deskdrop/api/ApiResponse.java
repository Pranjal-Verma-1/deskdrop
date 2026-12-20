package com.deskdrop.api;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ApiResponse {
    private ApiResponse() {}

    public static Map<String, Object> ok(Object data) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("data", data);
        return result;
    }

    public static Map<String, Object> ok(String message, Object data) {
        Map<String, Object> result = ok(data);
        result.put("message", message);
        return result;
    }

    public static Map<String, Object> list(Object data, long count) {
        Map<String, Object> result = ok(data);
        result.put("count", count);
        return result;
    }

    public static Map<String, Object> error(String message, String code) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("message", message);
        if (code != null && !code.isBlank()) result.put("code", code);
        return result;
    }

    public static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            result.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return result;
    }
}
