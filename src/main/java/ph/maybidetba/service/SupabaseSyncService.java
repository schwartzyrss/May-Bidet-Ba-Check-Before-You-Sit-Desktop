package ph.maybidetba.service;

import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.VenueDao;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.model.Venue;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.NormalizationUtil;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only Supabase cloud sync service for the desktop client.
 *
 * SECRET HYGIENE:
 *  - Strictly accepts ONLY SUPABASE_PUBLISHABLE_KEY (sb_publishable_...) for read-only RLS SELECT queries.
 *  - Rejects sb_secret_... keys in desktop code.
 *  - Uses `apikey` header properly for opaque Supabase publishable keys (no invalid Bearer JWT header).
 */
public class SupabaseSyncService {

    public record SyncResult(int fetchedRows, int venuesCreated, int restroomsImported, int skippedDuplicates) {
    }

    private final VenueDao venueDao;
    private final RestroomDao restroomDao;
    private final AuditLogDao auditLogDao;

    public SupabaseSyncService(VenueDao venueDao, RestroomDao restroomDao, AuditLogDao auditLogDao) {
        this.venueDao = venueDao;
        this.restroomDao = restroomDao;
        this.auditLogDao = auditLogDao;
    }

    public SyncResult syncFromSupabase(String supabaseUrl, String publishableKey, User actor)
            throws IOException, InterruptedException, SQLException {
        validateReadOnlyCredentials(supabaseUrl, publishableKey);

        String baseUrl = supabaseUrl.trim().replaceAll("/+$", "");
        String selectExpr = "id,location_detail,gender_access,bidet_status,water_pressure," +
                "has_tissue,has_soap,has_hand_dryer,is_paid,fee_php,last_reported_at," +
                "venues!inner(canonical_key,name,category,branch,city,province_or_region,address)";
        String encodedSelect = URLEncoder.encode(selectExpr, StandardCharsets.UTF_8);
        URI uri = URI.create(baseUrl + "/rest/v1/restrooms?select=" + encodedSelect + "&limit=500");

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(20))
                .header("apikey", publishableKey.trim())
                .header("Accept", "application/json")
                .header("User-Agent", "maybidetba-desktop-client/1.0")
                .GET();

        // Only attach Authorization Bearer for legacy JWT anon keys (never for opaque sb_publishable_ keys)
        String key = publishableKey.trim();
        if (!key.startsWith("sb_publishable_") && key.chars().filter(c -> c == '.').count() == 2) {
            reqBuilder.header("Authorization", "Bearer " + key);
        }

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        HttpResponse<String> response = client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Supabase read-only sync failed (HTTP " + response.statusCode() + "): "
                    + response.body().substring(0, Math.min(240, response.body().length())));
        }

        return importJsonPayload(response.body(), actor);
    }

    public void validateReadOnlyCredentials(String supabaseUrl, String publishableKey) {
        if (supabaseUrl == null || supabaseUrl.isBlank()) {
            throw new IllegalArgumentException("Supabase URL is required (set SUPABASE_URL or enter it in Settings).");
        }
        if (publishableKey == null || publishableKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Supabase Publishable Key is required (set SUPABASE_PUBLISHABLE_KEY or enter it in Settings).");
        }
        if (publishableKey.trim().startsWith("sb_secret_")) {
            throw new SecurityException(
                    "SECRET HYGIENE VIOLATION: Desktop app must ONLY use SUPABASE_PUBLISHABLE_KEY (sb_publishable_...), never SUPABASE_SECRET_KEY.");
        }
    }

    /** Parses a Supabase PostgREST JSON array and idempotently merges venues + restrooms into local SQLite. */
    @SuppressWarnings("unchecked")
    public SyncResult importJsonPayload(String jsonBody, User actor) throws SQLException {
        Object parsed = new MiniJsonParser(jsonBody).parse();
        if (!(parsed instanceof List<?> rows)) {
            throw new IllegalArgumentException("Unexpected Supabase response format (expected JSON array).");
        }

        List<Venue> existingVenues = new ArrayList<>(venueDao.findAll());
        List<Restroom> existingRestrooms = new ArrayList<>(restroomDao.findAllWithVenue());

        int venuesCreated = 0;
        int restroomsImported = 0;
        int skippedDuplicates = 0;

        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> rawRow)) {
                continue;
            }
            Map<String, Object> row = (Map<String, Object>) rawRow;
            Object venueObj = row.get("venues");
            if (!(venueObj instanceof Map<?, ?> rawVenue)) {
                continue;
            }
            Map<String, Object> vMap = (Map<String, Object>) rawVenue;

            String vName = str(vMap.get("name"));
            if (vName == null || vName.isBlank()) {
                continue;
            }
            String branch = str(vMap.get("branch"));
            String city = str(vMap.get("city"));
            String province = str(vMap.get("province_or_region"));
            String category = str(vMap.get("category"));
            String address = str(vMap.get("address"));

            String effectiveCity = (city != null && !city.isBlank()) ? city : "Unspecified";
            String effectiveProvince = (province != null && !province.isBlank()) ? province : "Philippines";

            Venue matchedVenue = findMatchingVenue(existingVenues, vName, effectiveCity);
            if (matchedVenue == null) {
                matchedVenue = venueDao.insert(new Venue(
                        0, vName,
                        (category != null && !category.isBlank()) ? category : "OTHER",
                        effectiveCity, effectiveProvince,
                        address != null ? address : "", null, null
                ));
                existingVenues.add(matchedVenue);
                venuesCreated++;
            }

            String locationDetail = str(row.get("location_detail"));
            if (locationDetail == null || locationDetail.isBlank()) {
                locationDetail = "General CR";
            }

            // Dedup check against existing restrooms in the same venue (matches both synced and local entries)
            long targetVenueId = matchedVenue.id();
            String normLoc = NormalizationUtil.normalize(locationDetail);
            boolean duplicate = existingRestrooms.stream().anyMatch(er ->
                    er.venueId() == targetVenueId
                            && (NormalizationUtil.normalize(er.landmarkHint()).equals(normLoc)
                            || NormalizationUtil.normalize(er.floorLevel() + " " + er.landmarkHint()).equals(normLoc)));
            if (duplicate) {
                skippedDuplicates++;
                continue;
            }

            BidetStatus bidetStatus = mapBidetStatus(str(row.get("bidet_status")), str(row.get("water_pressure")));
            GenderAccess gender = mapGenderAccess(str(row.get("gender_access")));
            double fee = num(row.get("fee_php"), 0.0);
            boolean hasTissue = bool(row.get("has_tissue"), false);
            boolean hasSoap = bool(row.get("has_soap"), false);
            boolean isPwd = gender == GenderAccess.PWD_ONLY;
            LocalDateTime now = LocalDateTime.now();

            Restroom inserted = restroomDao.insert(new Restroom(
                    0,
                    targetVenueId,
                    branch != null ? branch : "",
                    extractFloorPrefix(locationDetail),
                    locationDetail,
                    gender,
                    bidetStatus,
                    bidetStatus == BidetStatus.NONE ? BidetType.NONE : BidetType.STAINLESS_SPRAY,
                    Math.max(0.0, fee),
                    hasTissue,
                    hasSoap,
                    true,
                    false,
                    isPwd,
                    null,
                    VerificationStatus.VERIFIED,
                    now,
                    actor != null ? actor.id() : null,
                    now,
                    now,
                    null, null, null, null, null,
                    0.0, 0.0, 0.0, 0.0, 0, "Unrated", 0
            ));
            existingRestrooms.add(inserted);
            restroomsImported++;
        }

        auditLogDao.insert(new AuditLog(
                0,
                actor != null ? actor.id() : null,
                actor != null ? actor.displayName() : "SYSTEM",
                "SYNC_SUPABASE",
                "restrooms",
                0L,
                String.format("Read-only Supabase sync: fetched=%d, newVenues=%d, imported=%d, skipped=%d",
                        rows.size(), venuesCreated, restroomsImported, skippedDuplicates),
                LocalDateTime.now()
        ));

        return new SyncResult(rows.size(), venuesCreated, restroomsImported, skippedDuplicates);
    }

    private Venue findMatchingVenue(List<Venue> existing, String name, String city) {
        String normName = NormalizationUtil.normalize(name);
        String normCity = NormalizationUtil.normalize(city);
        for (Venue v : existing) {
            if (NormalizationUtil.normalize(v.name()).equals(normName)
                    && NormalizationUtil.normalize(v.cityMunicipality()).equals(normCity)) {
                return v;
            }
        }
        return null;
    }

    private BidetStatus mapBidetStatus(String supaBidet, String supaPressure) {
        if (supaBidet == null) return BidetStatus.NONE;
        return switch (supaBidet.toUpperCase()) {
            case "YES", "PARTIAL" -> "WEAK".equalsIgnoreCase(supaPressure)
                    ? BidetStatus.WEAK_PRESSURE : BidetStatus.WORKING;
            case "BROKEN" -> BidetStatus.BROKEN;
            case "NO", "TABO_ONLY" -> BidetStatus.NONE;
            default -> BidetStatus.WORKING;
        };
    }

    private GenderAccess mapGenderAccess(String supaGender) {
        if (supaGender == null) return GenderAccess.BOTH_SEPARATE;
        return switch (supaGender.toUpperCase()) {
            case "MALE" -> GenderAccess.MALE;
            case "FEMALE" -> GenderAccess.FEMALE;
            case "ALL_GENDER" -> GenderAccess.ALL_GENDER;
            case "PWD" -> GenderAccess.PWD_ONLY;
            default -> GenderAccess.BOTH_SEPARATE;
        };
    }

    private String extractFloorPrefix(String locationDetail) {
        String[] tokens = locationDetail.trim().split("\\s+");
        if (tokens.length > 0 && tokens[0].matches("(?i)(GF|UGF|LGF|B\\d+|\\d+F)")) {
            return tokens[0].toUpperCase();
        }
        return "Main";
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private boolean bool(Object o, boolean fallback) {
        return o instanceof Boolean b ? b : fallback;
    }

    private double num(Object o, double fallback) {
        if (o instanceof Number n) return n.doubleValue();
        if (o instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    /** Zero-dependency recursive-descent JSON parser for PostgREST responses. */
    static final class MiniJsonParser {
        private final String s;
        private int i;

        MiniJsonParser(String s) {
            this.s = s == null ? "" : s;
            this.i = 0;
        }

        Object parse() {
            skipWs();
            if (i >= s.length()) return null;
            return parseValue();
        }

        private Object parseValue() {
            skipWs();
            char c = s.charAt(i);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> expect("true", Boolean.TRUE);
                case 'f' -> expect("false", Boolean.FALSE);
                case 'n' -> expect("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            i++; // '{'
            skipWs();
            if (peek() == '}') {
                i++;
                return map;
            }
            while (i < s.length()) {
                skipWs();
                String key = parseString();
                skipWs();
                if (peek() != ':') throw new IllegalArgumentException("Expected ':' at index " + i);
                i++;
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                char next = peek();
                if (next == ',') {
                    i++;
                } else if (next == '}') {
                    i++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' at index " + i);
                }
            }
            return map;
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            i++; // '['
            skipWs();
            if (peek() == ']') {
                i++;
                return list;
            }
            while (i < s.length()) {
                list.add(parseValue());
                skipWs();
                char next = peek();
                if (next == ',') {
                    i++;
                } else if (next == ']') {
                    i++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' at index " + i);
                }
            }
            return list;
        }

        private String parseString() {
            if (peek() != '"') throw new IllegalArgumentException("Expected '\"' at index " + i);
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\' && i < s.length()) {
                    char esc = s.charAt(i++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            String hex = s.substring(i, Math.min(i + 4, s.length()));
                            sb.append((char) Integer.parseInt(hex, 16));
                            i += 4;
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Object parseNumber() {
            int start = i;
            while (i < s.length() && "0123456789+-.eE".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
            String token = s.substring(start, i);
            return token.contains(".") || token.contains("e") || token.contains("E")
                    ? Double.parseDouble(token)
                    : Long.parseLong(token);
        }

        private Object expect(String lit, Object val) {
            if (!s.startsWith(lit, i)) throw new IllegalArgumentException("Expected " + lit + " at index " + i);
            i += lit.length();
            return val;
        }

        private void skipWs() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private char peek() {
            return i < s.length() ? s.charAt(i) : '\0';
        }
    }
}
