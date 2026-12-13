package ph.maybidetba.service;

import ph.maybidetba.config.AppPreferences;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight Supabase Auth (GoTrue) client for unified Member accounts across Desktop and Mobile Web PWA.
 *
 * SECRET HYGIENE:
 *  - Strictly uses ONLY SUPABASE_PUBLISHABLE_KEY (sb_publishable_... or anon JWT).
 *  - Never accepts or transmits SUPABASE_SECRET_KEY.
 */
public class SupabaseAuthService {

    public record AuthSession(
            String userId,
            String email,
            String username,
            String displayName,
            String accessToken,
            String refreshToken,
            long expiresAtEpochSec,
            boolean emailConfirmationRequired
    ) {
        public boolean hasActiveToken() {
            return accessToken != null && !accessToken.isBlank();
        }

        public boolean isExpired() {
            return expiresAtEpochSec > 0 && Instant.now().getEpochSecond() >= (expiresAtEpochSec - 30);
        }
    }

    private final AppPreferences appPreferences;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    public SupabaseAuthService(AppPreferences appPreferences) {
        this.appPreferences = appPreferences;
    }

    public boolean isConfigured() {
        if (SupabaseSyncService.isCloudSyncDisabled()) {
            return false;
        }
        String url = appPreferences.getSupabaseUrl();
        String key = appPreferences.getSupabasePublishableKey();
        return url != null && !url.isBlank()
                && key != null && !key.isBlank()
                && !key.trim().startsWith("sb_secret_");
    }

    public static boolean isEmailIdentifier(String identifier) {
        if (identifier == null) return false;
        String t = identifier.trim();
        int at = t.indexOf('@');
        return at > 0 && t.indexOf('.', at) > at + 1 && !t.contains(" ");
    }

    public AuthSession signInWithEmail(String email, String password) throws IOException, InterruptedException {
        String baseUrl = activeBaseUrl();
        String key = activePublishableKey();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email.trim().toLowerCase());
        body.put("password", password);

        HttpResponse<String> resp = sendPost(
                URI.create(baseUrl + "/auth/v1/token?grant_type=password"),
                key,
                null,
                toJson(body)
        );
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new SecurityException(extractErrorMessage(resp.body(), "Invalid email or password."));
        }
        return parseAuthSession(resp.body(), email.trim().toLowerCase(), null);
    }

    public AuthSession signUpWithEmail(String email, String displayName, String password)
            throws IOException, InterruptedException {
        String baseUrl = activeBaseUrl();
        String key = activePublishableKey();
        String cleanEmail = email.trim().toLowerCase();
        String derivedUsername = deriveUsername(cleanEmail);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("display_name", displayName.trim());
        meta.put("username", derivedUsername);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", cleanEmail);
        body.put("password", password);
        body.put("data", meta);

        HttpResponse<String> resp = sendPost(
                URI.create(baseUrl + "/auth/v1/signup"),
                key,
                null,
                toJson(body)
        );
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalArgumentException(extractErrorMessage(resp.body(), "Could not create cloud account."));
        }
        return parseAuthSession(resp.body(), cleanEmail, displayName.trim());
    }

    public AuthSession refreshSession(String refreshToken) throws IOException, InterruptedException {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new IllegalArgumentException("Refresh token is required.");
        }
        String baseUrl = activeBaseUrl();
        String key = activePublishableKey();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("refresh_token", refreshToken.trim());

        HttpResponse<String> resp = sendPost(
                URI.create(baseUrl + "/auth/v1/token?grant_type=refresh_token"),
                key,
                null,
                toJson(body)
        );
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new SecurityException(extractErrorMessage(resp.body(), "Session expired. Please sign in again."));
        }
        return parseAuthSession(resp.body(), null, null);
    }

    public void signOut(String accessToken) {
        if (!isConfigured() || accessToken == null || accessToken.isBlank()) return;
        try {
            sendPost(URI.create(activeBaseUrl() + "/auth/v1/logout"), activePublishableKey(), accessToken, "{}");
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    public static AuthSession parseAuthSession(String jsonBody, String fallbackEmail, String fallbackDisplayName) {
        Object parsed = new SimpleJsonParser(jsonBody).parse();
        if (!(parsed instanceof Map<?, ?> rawRoot)) {
            throw new IllegalStateException("Unexpected Supabase Auth response.");
        }
        Map<String, Object> root = (Map<String, Object>) rawRoot;
        String accessToken = str(root.get("access_token"));
        String refreshToken = str(root.get("refresh_token"));
        long expiresAt = numLong(root.get("expires_at"), 0L);
        if (expiresAt == 0L) {
            long expiresIn = numLong(root.get("expires_in"), 0L);
            if (expiresIn > 0) {
                expiresAt = Instant.now().getEpochSecond() + expiresIn;
            }
        }

        Map<String, Object> userMap = (root.get("user") instanceof Map<?, ?> uRaw)
                ? (Map<String, Object>) uRaw
                : root;

        String userId = str(userMap.get("id"));
        String email = str(userMap.get("email"));
        if (email == null || email.isBlank()) email = fallbackEmail;

        String metaDisplay = null;
        String metaUsername = null;
        if (userMap.get("user_metadata") instanceof Map<?, ?> mRaw) {
            Map<String, Object> meta = (Map<String, Object>) mRaw;
            metaDisplay = str(meta.get("display_name"));
            metaUsername = str(meta.get("username"));
        }

        String displayName = (metaDisplay != null && !metaDisplay.isBlank())
                ? metaDisplay
                : (fallbackDisplayName != null && !fallbackDisplayName.isBlank()
                ? fallbackDisplayName
                : (email != null && email.contains("@") ? email.substring(0, email.indexOf('@')) : "Member"));

        String username = (metaUsername != null && !metaUsername.isBlank())
                ? metaUsername
                : deriveUsername(email);

        boolean needsConfirm = (accessToken == null || accessToken.isBlank());
        return new AuthSession(userId, email, username, displayName, accessToken, refreshToken, expiresAt, needsConfirm);
    }

    @SuppressWarnings("unchecked")
    public static String extractErrorMessage(String jsonBody, String fallback) {
        if (jsonBody == null || jsonBody.isBlank()) return fallback;
        try {
            Object parsed = new SimpleJsonParser(jsonBody).parse();
            if (parsed instanceof Map<?, ?> raw) {
                Map<String, Object> map = (Map<String, Object>) raw;
                for (String k : List.of("msg", "error_description", "message", "error")) {
                    String val = str(map.get(k));
                    if (val != null && !val.isBlank()) {
                        return val;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    public static String deriveUsername(String email) {
        if (email == null || email.isBlank()) return "member";
        String local = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
        String cleaned = local.trim().toLowerCase().replaceAll("[^a-z0-9_.-]", "_");
        if (cleaned.length() < 3) cleaned = cleaned + "_user";
        if (cleaned.length() > 30) cleaned = cleaned.substring(0, 30);
        return cleaned;
    }

    private HttpResponse<String> sendPost(URI uri, String pubKey, String bearerToken, String jsonBody)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("apikey", pubKey)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("User-Agent", "maybidetba-desktop-auth/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.header("Authorization", "Bearer " + bearerToken.trim());
        } else if (!pubKey.startsWith("sb_publishable_") && pubKey.chars().filter(c -> c == '.').count() == 2) {
            builder.header("Authorization", "Bearer " + pubKey);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String activeBaseUrl() {
        String url = appPreferences.getSupabaseUrl();
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("Supabase URL is not configured.");
        }
        return url.trim().replaceAll("/+$", "");
    }

    private String activePublishableKey() {
        String key = appPreferences.getSupabasePublishableKey();
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("Supabase Publishable Key is not configured.");
        }
        if (key.trim().startsWith("sb_secret_")) {
            throw new SecurityException("SECRET HYGIENE VIOLATION: Never use SUPABASE_SECRET_KEY in desktop auth.");
        }
        return key.trim();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private static long numLong(Object o, long def) {
        if (o instanceof Number n) return n.longValue();
        if (o != null) {
            try { return Long.parseLong(String.valueOf(o).trim()); } catch (Exception ignored) {}
        }
        return def;
    }

    private static String toJson(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof String s) return "\"" + escapeJson(s) + "\"";
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append("\"").append(escapeJson(String.valueOf(e.getKey()))).append("\":").append(toJson(e.getValue()));
            }
            return sb.append('}').toString();
        }
        if (value instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(toJson(list.get(i)));
            }
            return sb.append(']').toString();
        }
        return "\"" + escapeJson(value.toString()) + "\"";
    }

    private static String escapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    private static final class SimpleJsonParser {
        private final String s;
        private int pos;

        SimpleJsonParser(String s) {
            this.s = s != null ? s : "";
        }

        Object parse() {
            skipWs();
            return parseValue();
        }

        private Object parseValue() {
            skipWs();
            if (pos >= s.length()) return null;
            char c = s.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't') { pos += 4; return Boolean.TRUE; }
            if (c == 'f') { pos += 5; return Boolean.FALSE; }
            if (c == 'n') { pos += 4; return null; }
            return parseNumber();
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++;
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
            while (pos < s.length()) {
                skipWs();
                String key = parseString();
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ':') pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == '}') { pos++; break; }
                break;
            }
            return map;
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            pos++;
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == ']') { pos++; break; }
                break;
            }
            return list;
        }

        private String parseString() {
            StringBuilder sb = new StringBuilder();
            if (pos < s.length() && s.charAt(pos) == '"') pos++;
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') break;
                if (c == '\\' && pos < s.length()) {
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 <= s.length()) {
                                sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                                pos += 4;
                            }
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Number parseNumber() {
            int start = pos;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') pos++;
                else break;
            }
            String num = s.substring(start, pos);
            if (num.contains(".") || num.contains("e") || num.contains("E")) {
                return Double.parseDouble(num);
            }
            return Long.parseLong(num);
        }

        private void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }
    }
}
