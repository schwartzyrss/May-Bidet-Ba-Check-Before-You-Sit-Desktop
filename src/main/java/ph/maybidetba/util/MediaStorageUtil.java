package ph.maybidetba.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

public final class MediaStorageUtil {

    private static Path photosDir() {
        String appHome = System.getProperty("maybidetba.home");
        if (appHome != null && !appHome.isBlank()) {
            return Paths.get(appHome.trim(), "data", "photos");
        }
        return Paths.get("data", "photos");
    }

    private MediaStorageUtil() {}

    public static String storePhoto(File sourceFile) throws IOException {
        if (sourceFile == null || !sourceFile.exists()) {
            throw new IllegalArgumentException("Photo file does not exist.");
        }
        Path dir = photosDir();
        Files.createDirectories(dir);
        String sanitizedName = sourceFile.getName().replaceAll("[^a-zA-Z0-9._-]", "_");
        Path dest = dir.resolve(System.currentTimeMillis() + "_" + sanitizedName);
        Files.copy(sourceFile.toPath(), dest, StandardCopyOption.REPLACE_EXISTING);
        return dest.toString();
    }

    public static File resolvePhoto(String photoPath) {
        if (photoPath == null || photoPath.isBlank()) {
            return null;
        }
        File f = new File(photoPath);
        return f.exists() ? f : null;
    }
}
