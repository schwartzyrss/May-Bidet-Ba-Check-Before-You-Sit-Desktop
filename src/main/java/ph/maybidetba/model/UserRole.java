package ph.maybidetba.model;

public enum UserRole {
    VIEWER("Viewer"),
    CONTRIBUTOR("Contributor"),
    MODERATOR("Moderator"),
    ADMIN("Admin");

    private final String label;

    UserRole(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean canModerate() {
        return this == MODERATOR || this == ADMIN;
    }

    public boolean canContribute() {
        return this == CONTRIBUTOR || this == MODERATOR || this == ADMIN;
    }
}
