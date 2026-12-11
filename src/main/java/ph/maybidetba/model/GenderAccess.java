package ph.maybidetba.model;

public enum GenderAccess {
    MALE("Male"),
    FEMALE("Female"),
    BOTH_SEPARATE("Male & Female (Separate)"),
    ALL_GENDER("All-Gender"),
    PWD_ONLY("PWD Only");

    private final String label;

    GenderAccess(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
