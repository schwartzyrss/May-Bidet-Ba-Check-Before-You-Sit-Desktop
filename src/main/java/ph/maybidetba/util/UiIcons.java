package ph.maybidetba.util;

import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.VerificationStatus;

/**
 * Crisp, zero-dependency vector icon factory (16x16 / 24x24 viewBox SVG paths)
 * and shared semantic pill class helpers for consistent badge hierarchy across all views.
 */
public final class UiIcons {

    // 24x24 Material / Lucide-style filled/geometric paths (render cleanly via -fx-fill)
    public static final String DROPLET =
            "M12 2.69l5.66 5.66a8 8 0 1 1-11.31 0z";
    public static final String BOLT =
            "M13 2L3 14h7l-1 8 10-12h-7l1-8z";
    public static final String LIST_GRID =
            "M3 5h18v2H3V5zm0 6h18v2H3v-2zm0 6h18v2H3v-2z";
    public static final String STAR =
            "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z";
    public static final String PLUS_CIRCLE =
            "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 11h4v-2h-4V7h-2v4H7v2h4v4h2v-4z";
    public static final String SHIELD_CHECK =
            "M12 2L4 5v6.09c0 5.05 3.41 9.76 8 10.91 4.59-1.15 8-5.86 8-10.91V5l-8-3zm-1.2 13.5l-3.3-3.3 1.41-1.41 1.89 1.88 4.29-4.29 1.41 1.42-5.7 5.7z";
    public static final String SPARKLES =
            "M12 2l1.8 5.2L19 9l-5.2 1.8L12 16l-1.8-5.2L5 9l5.2-1.8L12 2zm7 12l.9 2.6 2.6.9-2.6.9-.9 2.6-.9-2.6-2.6-.9 2.6-.9.9-2.6z";
    public static final String SLIDERS =
            "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z";
    public static final String MOON =
            "M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z";
    public static final String SUN =
            "M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10zm0-5h0v3m0 14v3M4.22 4.22l2.12 2.12m11.32 11.32l2.12 2.12M2 12h3m14 0h3M4.22 19.78l2.12-2.12M17.66 6.34l2.12-2.12";
    public static final String SUN_FILLED =
            "M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10zm-1-5h2v3h-2V2zm0 17h2v3h-2v-3zM2 11h3v2H2v-2zm17 0h3v2h-3v-2zM4.93 6.34l1.41-1.41 2.12 2.12-1.41 1.41-2.12-2.12zm10.61 10.61l1.41-1.41 2.12 2.12-1.41 1.41-2.12-2.12zM17.66 4.93l1.41 1.41-2.12 2.12-1.41-1.41 2.12-2.12zM7.05 15.54l1.41 1.41-2.12 2.12-1.41-1.41 2.12-2.12z";
    public static final String SEARCH =
            "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z";
    public static final String FREE_TAG =
            "M21.41 11.58l-9-9C12.05 2.22 11.55 2 11 2H4c-1.1 0-2 .9-2 2v7c0 .55.22 1.05.59 1.42l9 9c.36.36.86.58 1.41.58s1.05-.22 1.41-.59l7-7c.37-.36.59-.86.59-1.41s-.23-1.06-.59-1.42zM5.5 7C4.67 7 4 6.33 4 5.5S4.67 4 5.5 4 7 4.67 7 5.5 6.33 7 5.5 7z";
    public static final String ACCESSIBLE =
            "M12 4a2 2 0 1 0 0 4 2 2 0 0 0 0-4zm-1 6v5.5h4.5l2 4.5 1.8-.8-2.4-5.2H13v-2h4v-2h-6zm-2.5 3.5a4.5 4.5 0 1 0 5.95 4.25l-1.5-3.35A3 3 0 1 1 8.5 13.5z";
    public static final String TISSUE =
            "M19 5H5c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm-7 9c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3z";
    public static final String EYE =
            "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17a5 5 0 1 1 0-10 5 5 0 0 1 0 10zm0-8a3 3 0 1 0 0 6 3 3 0 0 0 0-6z";
    public static final String EYE_OFF =
            "M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46A11.8 11.8 0 0 0 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2zm4.31-.78l3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z";
    public static final String MAP_PIN =
            "M12 2C8.13 2 5 5.13 5 9c0 5.25 7 13 7 13s7-7.75 7-13c0-3.87-3.13-7-7-7zm0 9.5a2.5 2.5 0 1 1 0-5 2.5 2.5 0 0 1 0 5z";

    private UiIcons() {
    }

    public static Node icon(String pathData, double size, String styleClass) {
        SVGPath svg = new SVGPath();
        svg.setContent(pathData);
        svg.getStyleClass().add(styleClass);

        double scale = size / 24.0;
        svg.setScaleX(scale);
        svg.setScaleY(scale);

        StackPane holder = new StackPane(svg);
        holder.setMinSize(size, size);
        holder.setPrefSize(size, size);
        holder.setMaxSize(size, size);
        return holder;
    }

    public static String pillClassForBidet(BidetStatus status) {
        if (status == null) {
            return "pill-slate";
        }
        return switch (status) {
            case WORKING -> "pill-bidet-ok";
            case WEAK_PRESSURE, PAY_LOUNGE_ONLY -> "pill-amber";
            case BROKEN, NONE -> "pill-red";
        };
    }

    public static String pillClassForVerification(VerificationStatus status) {
        if (status == null) {
            return "pill-slate";
        }
        return switch (status) {
            case VERIFIED -> "pill-verified";
            case PENDING, NEEDS_RECHECK -> "pill-amber";
            case ARCHIVED -> "pill-slate";
        };
    }

    public static String pillClassForScore(double score, String badge) {
        if (badge == null || "Unrated".equalsIgnoreCase(badge) || score <= 0.0) {
            return "pill-slate";
        }
        if ("Emergency Only".equalsIgnoreCase(badge) || score < 2.5) {
            return "pill-red";
        }
        if (score >= 4.25 || "Elite Throne".equalsIgnoreCase(badge)) {
            return "pill-gold";
        }
        return "pill-info";
    }
}
