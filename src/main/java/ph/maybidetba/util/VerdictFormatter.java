package ph.maybidetba.util;

import ph.maybidetba.model.Restroom;

import java.util.ArrayList;
import java.util.List;

/**
 * Formats compact, clipboard-friendly restroom verdicts for pasting into Messenger, Viber, or chat groups.
 */
public final class VerdictFormatter {

    private VerdictFormatter() {
    }

    public static String formatShareableVerdict(Restroom r) {
        if (r == null) {
            return "";
        }
        String scorePart = r.reviewCount() > 0
                ? String.format("★ %.2f (%s, %d %s)", r.weightedScore(), r.badge(), r.reviewCount(),
                r.reviewCount() == 1 ? "review" : "reviews")
                : "Unrated";

        String feePart = r.isFree() ? "Free" : String.format("PHP %.0f", r.accessFeePhp());

        List<String> amenities = new ArrayList<>();
        if (r.pwdAccessible()) amenities.add("PWD");
        if (r.hasTissue()) amenities.add("Tissue");
        if (r.hasSoap()) amenities.add("Soap");
        if (r.hasWorkingLock()) amenities.add("Lock");
        if (r.hasAircon()) amenities.add("Aircon");
        String amenityPart = amenities.isEmpty() ? "Basic CR" : String.join(", ", amenities);

        String cityPart = (r.venueCity() != null && !r.venueCity().isBlank())
                ? " (" + r.venueCity() + ")"
                : "";

        return String.format("%s%s — %s | %s | %s | %s | %s [May Bidet Ba?]",
                r.displayLabel(),
                cityPart,
                r.bidetStatus().getLabel(),
                scorePart,
                feePart,
                r.genderAccess().getLabel(),
                amenityPart);
    }
}
