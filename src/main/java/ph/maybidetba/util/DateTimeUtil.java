package ph.maybidetba.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class DateTimeUtil {

    private static final DateTimeFormatter ISO_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm");
    private static final DateTimeFormatter DATE_ONLY_FORMAT = DateTimeFormatter.ofPattern("MMM dd, yyyy");

    private DateTimeUtil() {}

    public static String toIso(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.format(ISO_FORMAT);
    }

    public static LocalDateTime fromIso(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return LocalDateTime.parse(text, ISO_FORMAT);
    }

    public static String formatDisplay(LocalDateTime dateTime) {
        return dateTime == null ? "—" : dateTime.format(DISPLAY_FORMAT);
    }

    public static String formatDateOnly(LocalDateTime dateTime) {
        return dateTime == null ? "—" : dateTime.format(DATE_ONLY_FORMAT);
    }
}
