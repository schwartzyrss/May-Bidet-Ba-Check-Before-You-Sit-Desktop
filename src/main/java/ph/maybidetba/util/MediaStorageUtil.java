package ph.maybidetba.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

public final class MediaStorageUtil {

    private static final Path PHOTOS_DIR = Paths.get("data", "photos");

    private MediaStorageUtil() {}

    public static String storePhoto(File sourceFile) throws IOException {
        if (sourceFile == null || !sourceFile.exists()) {
            throw new IllegalArgumentException("Photo file does not exist.");
        }
        Files.createDirectories(PHOTOS_DIR);
        String sanitizedName = sourceFile.getName().replaceAll("[^a-zA-Z0-9._-]", "_");
        Path dest = PHOTOS_DIR.resolve(System.currentTimeMillis() + "_" + sanitizedName);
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
