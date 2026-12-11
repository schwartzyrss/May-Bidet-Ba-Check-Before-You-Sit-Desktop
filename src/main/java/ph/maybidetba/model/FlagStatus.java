package ph.maybidetba.model;

public enum FlagStatus {
    OPEN("Open"),
    RESOLVED("Resolved"),
    DISMISSED("Dismissed");

    private final String label;

    FlagStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
