package ph.maybidetba.model;

import java.time.LocalDateTime;

public record Restroom(
        long id,
        long venueId,
        String buildingWing,
        String floorLevel,
        String landmarkHint,
        GenderAccess genderAccess,
        BidetStatus bidetStatus,
        BidetType bidetType,
        double accessFeePhp,
        boolean hasTissue,
        boolean hasSoap,
        boolean hasWorkingLock,
        boolean hasAircon,
        boolean pwdAccessible,
        String photoPath,
        VerificationStatus verificationStatus,
        LocalDateTime lastVerifiedAt,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        // Joined venue & aggregated review/flag fields
        String venueName,
        String venueCategory,
        String venueCity,
        String venueProvince,
        String venueAddress,
        double avgPoopability,
        double avgCleanliness,
        double avgWaterPressure,
        double weightedScore,
        int reviewCount,
        String badge,
        int openFlagCount
) {
    public boolean isFree() {
        return accessFeePhp <= 0.0;
    }

    public String displayLabel() {
        String v = venueName != null ? venueName : "Venue #" + venueId;
        String wing = (buildingWing != null && !buildingWing.isBlank()) ? buildingWing + " • " : "";
        return v + " — " + wing + floorLevel + " (" + landmarkHint + ")";
    }

    @Override
    public String toString() {
        return displayLabel();
    }
}
