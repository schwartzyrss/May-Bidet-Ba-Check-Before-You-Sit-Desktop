package ph.maybidetba.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight local .env reader for desktop configuration.
 * Precedence: OS environment variable > local .env file > empty string.
 * Never logs or writes secret keys.
 */
public final class EnvLoader {

    private static volatile Map<String, String> cachedDotEnv;

    private EnvLoader() {
    }

    public static String get(String key) {
        String env = System.getenv(key);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return loadDotEnv().getOrDefault(key, "");
    }

    public static synchronized void reload() {
        cachedDotEnv = null;
        loadDotEnv();
    }

    private static Map<String, String> loadDotEnv() {
        if (cachedDotEnv != null) {
            return cachedDotEnv;
        }
        Map<String, String> map = new HashMap<>();
        Path envPath = resolveDotEnvPath();
        if (envPath != null && Files.isRegularFile(envPath)) {
            try {
                List<String> lines = Files.readAllLines(envPath, StandardCharsets.UTF_8);
                for (String raw : lines) {
                    String line = raw.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int eq = line.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String k = line.substring(0, eq).trim();
                    String v = line.substring(eq + 1).trim();
                    if ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))) {
                        v = v.substring(1, v.length() - 1);
                    }
                    if (!k.isEmpty() && !v.isEmpty()) {
                        map.put(k, v);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        cachedDotEnv = map;
        return map;
    }

    private static Path resolveDotEnvPath() {
        Path cwdEnv = Paths.get(".env");
        if (Files.isRegularFile(cwdEnv)) {
            return cwdEnv;
        }
        String appHome = System.getProperty("maybidetba.home");
        if (appHome != null && !appHome.isBlank()) {
            Path homeEnv = Paths.get(appHome.trim(), ".env");
            if (Files.isRegularFile(homeEnv)) {
                return homeEnv;
            }
        }
        return cwdEnv;
    }
}
