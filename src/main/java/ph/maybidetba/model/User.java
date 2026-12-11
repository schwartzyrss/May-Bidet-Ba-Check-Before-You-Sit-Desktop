package ph.maybidetba.model;

import java.time.LocalDateTime;

public record User(
        long id,
        String username,
        String passwordHash,
        String displayName,
        UserRole role,
        LocalDateTime createdAt
) {
    @Override
    public String toString() {
        return displayName + " (" + (role != null ? role.getLabel() : "Unknown") + ")";
    }
}
