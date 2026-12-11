package ph.maybidetba.model;

public enum BidetStatus {
    WORKING("Working Bidet"),
    WEAK_PRESSURE("Weak Pressure"),
    BROKEN("Broken Bidet"),
    NONE("No Bidet"),
    PAY_LOUNGE_ONLY("Pay Lounge Only");

    private final String label;

    BidetStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isUnavailable() {
        return this == NONE || this == BROKEN;
    }
}
