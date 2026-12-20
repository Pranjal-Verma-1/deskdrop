package com.deskdrop.user;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class PasswordRules {
    private PasswordRules() {}
    public static Map<String, Object> check(String password) {
        String p = password == null ? "" : password;
        boolean minLength = p.length() >= 8;
        boolean upper = p.matches("(?s).*[A-Z].*");
        boolean lower = p.matches("(?s).*[a-z].*");
        boolean number = p.matches("(?s).*[0-9].*");
        boolean special = p.matches("(?s).*[^A-Za-z0-9\\s].*");
        return Map.of("minLength", minLength, "hasUpper", upper, "hasLower", lower,
                "hasNumber", number, "hasSpecial", special);
    }
    public static List<String> errors(String password) {
        Map<String, Object> checks = check(password);
        List<String> errors = new ArrayList<>();
        if (!Boolean.TRUE.equals(checks.get("minLength"))) errors.add("Password must be at least 8 characters long");
        if (!Boolean.TRUE.equals(checks.get("hasUpper"))) errors.add("Password must contain at least one uppercase letter (A–Z)");
        if (!Boolean.TRUE.equals(checks.get("hasLower"))) errors.add("Password must contain at least one lowercase letter (a–z)");
        if (!Boolean.TRUE.equals(checks.get("hasNumber"))) errors.add("Password must contain at least one number (0–9)");
        if (!Boolean.TRUE.equals(checks.get("hasSpecial"))) errors.add("Password must contain at least one special character (e.g. !@#$%^&*)");
        return errors;
    }
}
