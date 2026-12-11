package ph.maybidetba.model;

import java.time.LocalDateTime;

public record StatusReport(
        long id,
        long restroomId,
        Long reportedBy,
        String reporterName,
        FlagIssueType issueType,
        String details,
        FlagStatus status,
        Long resolvedBy,
        LocalDateTime createdAt,
        String restroomLabel,
        String venueName
) {}
