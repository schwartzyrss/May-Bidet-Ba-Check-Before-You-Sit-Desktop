package ph.maybidetba.model;

public enum CrowdLevel {
    QUIET("Quiet"),
    MODERATE("Moderate"),
    BUSY("Busy");

    private final String label;

    CrowdLevel(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
