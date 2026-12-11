package ph.maybidetba.model;

public enum BidetType {
    STAINLESS_SPRAY("Stainless Spray"),
    PLASTIC_SPRAY("Plastic Spray"),
    JAPANESE_WASHLET("Japanese Washlet"),
    INTEGRATED("Integrated Bidet"),
    NONE("None");

    private final String label;

    BidetType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
