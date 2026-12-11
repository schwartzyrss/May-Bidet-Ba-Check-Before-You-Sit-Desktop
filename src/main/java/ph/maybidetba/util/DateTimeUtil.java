package ph.maybidetba.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public final class DateTimeUtil {

    private static final DateTimeFormatter ISO_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final DateTimeFormatter SQLITE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm");
    private static final DateTimeFormatter DATE_ONLY_FORMAT = DateTimeFormatter.ofPattern("MMM dd, yyyy");

    private DateTimeUtil() {}

    public static String toIso(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(ISO_FORMAT);
    }

    /**
     * Parses ISO-8601 local timestamps, SQLite space-separated timestamps ("yyyy-MM-dd HH:mm:ss"),
     * Supabase timestamptz strings ("...+00:00" / "...Z"), and date-only strings ("yyyy-MM-dd").
     */
    public static LocalDateTime fromIso(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        // Fast path: standard ISO_LOCAL_DATE_TIME (e.g. 2026-12-11T09:57:31)
        try {
            return LocalDateTime.parse(trimmed, ISO_FORMAT);
        } catch (DateTimeParseException ignored) {
        }
        // Offset / UTC timestamptz from Supabase (e.g. 2026-12-11T09:57:31.123456+00:00 or ...Z)
        try {
            return OffsetDateTime.parse(trimmed).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        // SQLite CURRENT_TIMESTAMP space-separated format (with optional fractional seconds / offset)
        if (trimmed.length() >= 19 && trimmed.charAt(10) == ' ') {
            String normalized = trimmed.substring(0, 10) + "T" + trimmed.substring(11);
            try {
                return LocalDateTime.parse(normalized, ISO_FORMAT);
            } catch (DateTimeParseException ignored) {
            }
            try {
                return OffsetDateTime.parse(normalized).toLocalDateTime();
            } catch (DateTimeParseException ignored) {
            }
            try {
                return LocalDateTime.parse(trimmed.substring(0, 19), SQLITE_FORMAT);
            } catch (DateTimeParseException ignored) {
            }
        }
        // Date-only fallback (e.g. 2026-12-11)
        if (trimmed.length() == 10) {
            try {
                return LocalDate.parse(trimmed).atStartOfDay();
            } catch (DateTimeParseException ignored) {
            }
        }
        return null;
    }

    public static String formatDisplay(LocalDateTime dateTime) {
        return dateTime == null ? "—" : dateTime.format(DISPLAY_FORMAT);
    }

    public static String formatDateOnly(LocalDateTime dateTime) {
        return dateTime == null ? "—" : dateTime.format(DATE_ONLY_FORMAT);
    }
}
