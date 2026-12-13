package ph.maybidetba.config;

import java.util.prefs.Preferences;

/**
 * Lightweight user preferences persisted across application restarts via Java Preferences API.
 * Never stores secret keys (only UI preferences and optional public read-only Supabase URL/publishable key).
 */
public final class AppPreferences {

    private static final String KEY_DARK_THEME = "ui.darkTheme";
    private static final String KEY_LAST_USERNAME = "session.lastUsername";
    private static final String KEY_EMERGENCY_SORT = "emergency.sortMode";
    private static final String KEY_SUPABASE_URL = "supabase.url";
    private static final String KEY_SUPABASE_PUB_KEY = "supabase.publishableKey";
    private static final String KEY_CLOUD_REFRESH_TOKEN = "supabase.auth.refreshToken";
    private static final String KEY_CLOUD_EMAIL = "supabase.auth.email";

    private final Preferences prefs;

    public AppPreferences() {
        this(Preferences.userNodeForPackage(AppPreferences.class));
    }

    public AppPreferences(Preferences prefs) {
        this.prefs = prefs;
    }

    public boolean isDarkTheme() {
        return prefs.getBoolean(KEY_DARK_THEME, false);
    }

    public void setDarkTheme(boolean dark) {
        prefs.putBoolean(KEY_DARK_THEME, dark);
    }

    public String getLastUsername() {
        return prefs.get(KEY_LAST_USERNAME, "contributor");
    }

    public void setLastUsername(String username) {
        if (username != null && !username.isBlank()) {
            prefs.put(KEY_LAST_USERNAME, username.trim());
        }
    }

    public String getEmergencySortMode() {
        return prefs.get(KEY_EMERGENCY_SORT, "Highest Rated");
    }

    public void setEmergencySortMode(String sortMode) {
        if (sortMode != null && !sortMode.isBlank()) {
            prefs.put(KEY_EMERGENCY_SORT, sortMode);
        }
    }

    public static final String DEFAULT_SUPABASE_URL = "https://rhcglsyxklgsddbjecrk.supabase.co";

    public String getSupabaseUrl() {
        String env = EnvLoader.get("SUPABASE_URL");
        if (!env.isBlank()) {
            return env;
        }
        String saved = prefs.get(KEY_SUPABASE_URL, "");
        return saved.isBlank() ? DEFAULT_SUPABASE_URL : saved;
    }

    public void setSupabaseUrl(String url) {
        prefs.put(KEY_SUPABASE_URL, url == null ? "" : url.trim());
    }

    public String getSupabasePublishableKey() {
        String env = EnvLoader.get("SUPABASE_PUBLISHABLE_KEY");
        if (!env.isBlank()) {
            return env;
        }
        return prefs.get(KEY_SUPABASE_PUB_KEY, "");
    }

    public void setSupabasePublishableKey(String publishableKey) {
        String trimmed = publishableKey == null ? "" : publishableKey.trim();
        if (trimmed.startsWith("sb_secret_")) {
            throw new IllegalArgumentException(
                    "Desktop client must ONLY store SUPABASE_PUBLISHABLE_KEY (sb_publishable_...), never a secret key.");
        }
        prefs.put(KEY_SUPABASE_PUB_KEY, trimmed);
    }

    public String getCloudRefreshToken() {
        return prefs.get(KEY_CLOUD_REFRESH_TOKEN, "");
    }

    public String getCloudEmail() {
        return prefs.get(KEY_CLOUD_EMAIL, "");
    }

    public void saveCloudSession(String email, String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            prefs.put(KEY_CLOUD_REFRESH_TOKEN, refreshToken.trim());
        }
        if (email != null && !email.isBlank()) {
            prefs.put(KEY_CLOUD_EMAIL, email.trim().toLowerCase());
        }
    }

    public void clearCloudSession() {
        prefs.remove(KEY_CLOUD_REFRESH_TOKEN);
        prefs.remove(KEY_CLOUD_EMAIL);
    }
}
