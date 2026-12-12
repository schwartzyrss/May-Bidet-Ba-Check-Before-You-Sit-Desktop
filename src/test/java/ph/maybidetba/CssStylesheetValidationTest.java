package ph.maybidetba;

import javafx.css.CssParser;
import javafx.css.Stylesheet;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class CssStylesheetValidationTest {

    @Test
    void allStylesheetsParseCleanlyWithZeroJavaFxCssErrors() throws Exception {
        CssParser parser = new CssParser();
        for (String resource : List.of("/css/light.css", "/css/dark.css", "/css/base.css")) {
            CssParser.errorsProperty().clear();
            URL url = getClass().getResource(resource);
            assertNotNull(url, "Missing stylesheet resource: " + resource);
            Stylesheet sheet = parser.parse(url);
            assertNotNull(sheet, "Failed to parse stylesheet: " + resource);
            assertFalse(sheet.getRules().isEmpty(), "Expected rules in stylesheet: " + resource);
            assertTrue(CssParser.errorsProperty().isEmpty(),
                    "CSS parser errors in " + resource + ": " + CssParser.errorsProperty());
        }
    }

    @Test
    void allBaseTokensExistInBothLightAndDarkThemes() throws Exception {
        String base = Files.readString(Path.of("src/main/resources/css/base.css"), StandardCharsets.UTF_8);
        String light = Files.readString(Path.of("src/main/resources/css/light.css"), StandardCharsets.UTF_8);
        String dark = Files.readString(Path.of("src/main/resources/css/dark.css"), StandardCharsets.UTF_8);

        Set<String> used = extractTokens(base, Pattern.compile("-color-[a-z0-9-]+"));
        Set<String> lightDefined = extractTokens(light, Pattern.compile("(-color-[a-z0-9-]+)\\s*:"));
        Set<String> darkDefined = extractTokens(dark, Pattern.compile("(-color-[a-z0-9-]+)\\s*:"));

        Set<String> missingLight = new HashSet<>(used);
        missingLight.removeAll(lightDefined);
        Set<String> missingDark = new HashSet<>(used);
        missingDark.removeAll(darkDefined);

        assertTrue(missingLight.isEmpty(), "Tokens missing in light.css: " + missingLight);
        assertTrue(missingDark.isEmpty(), "Tokens missing in dark.css: " + missingDark);
        // Guard against JavaFX Region minWidth=2*radius overflow bug (e.g., slider tracks stretching across screen)
        assertFalse(base.contains("999"), "Avoid 999px corner radii in JavaFX CSS; use bounded radii instead.");
    }

    @Test
    void stylesheetsEnforceStrictFlatDesignZeroShadowsOrGradients() throws Exception {
        for (String path : List.of(
                "src/main/resources/css/light.css",
                "src/main/resources/css/dark.css",
                "src/main/resources/css/base.css"
        )) {
            String css = Files.readString(Path.of(path), StandardCharsets.UTF_8).toLowerCase();
            assertFalse(css.contains("dropshadow("), "Flat design violation: dropshadow found in " + path);
            assertFalse(css.contains("innershadow("), "Flat design violation: innershadow found in " + path);
            assertFalse(css.contains("linear-gradient("), "Flat design violation: linear-gradient found in " + path);
            assertFalse(css.contains("radial-gradient("), "Flat design violation: radial-gradient found in " + path);
        }
    }

    private Set<String> extractTokens(String css, Pattern pattern) {
        Set<String> out = new HashSet<>();
        Matcher m = pattern.matcher(css);
        while (m.find()) {
            out.add(m.groupCount() >= 1 ? m.group(1) : m.group(0));
        }
        return out;
    }
}
