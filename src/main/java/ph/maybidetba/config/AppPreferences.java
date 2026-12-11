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

    public String getSupabaseUrl() {
        String env = System.getenv("SUPABASE_URL");
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return prefs.get(KEY_SUPABASE_URL, "");
    }

    public void setSupabaseUrl(String url) {
        prefs.put(KEY_SUPABASE_URL, url == null ? "" : url.trim());
    }

    public String getSupabasePublishableKey() {
        String env = System.getenv("SUPABASE_PUBLISHABLE_KEY");
        if (env != null && !env.isBlank()) {
            return env.trim();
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
}
