package ph.maybidetba.model;

public record Venue(
        long id,
        String name,
        String category,
        String cityMunicipality,
        String provinceRegion,
        String addressNotes,
        Double latitude,
        Double longitude
) {
    @Override
    public String toString() {
        return name + " - " + cityMunicipality + ", " + provinceRegion;
    }
}
