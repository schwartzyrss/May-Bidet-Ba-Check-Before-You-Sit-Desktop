package ph.maybidetba.model;

public enum VerificationStatus {
    PENDING("Pending Review"),
    VERIFIED("Verified"),
    NEEDS_RECHECK("Needs Recheck"),
    ARCHIVED("Archived");

    private final String label;

    VerificationStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
