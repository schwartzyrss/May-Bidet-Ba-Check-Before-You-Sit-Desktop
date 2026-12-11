package ph.maybidetba.util;

public final class ValidationUtil {

    private ValidationUtil() {}

    public static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    public static boolean isValidRating(int value) {
        return value >= 1 && value <= 5;
    }

    public static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }
}
