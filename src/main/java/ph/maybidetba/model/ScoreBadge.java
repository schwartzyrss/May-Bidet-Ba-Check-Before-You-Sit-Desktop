package ph.maybidetba.model;

public enum ScoreBadge {
    ELITE_THRONE("Elite Throne"),
    BIDET_APPROVED("Bidet Approved"),
    USABLE("Usable"),
    EMERGENCY_ONLY("Emergency Only"),
    UNRATED("Unrated");

    private final String label;

    ScoreBadge(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
