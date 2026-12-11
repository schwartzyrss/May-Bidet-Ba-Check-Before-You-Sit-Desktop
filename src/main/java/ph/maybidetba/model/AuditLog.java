package ph.maybidetba.model;

import java.time.LocalDateTime;

public record AuditLog(
        long id,
        Long actorId,
        String actorName,
        String action,
        String targetTable,
        long targetId,
        String summary,
        LocalDateTime createdAt
) {}
