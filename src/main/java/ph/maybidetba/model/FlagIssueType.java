package ph.maybidetba.model;

public enum FlagIssueType {
    BIDET_BROKEN("Bidet Broken"),
    NO_WATER("No Water"),
    FEE_CHANGED("Fee Changed"),
    CLOSED_RENOVATION("Closed / Renovation"),
    FIXED_WORKING("Fixed & Working");

    private final String label;

    FlagIssueType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isCriticalOutage() {
        return this == BIDET_BROKEN || this == NO_WATER;
    }
}
