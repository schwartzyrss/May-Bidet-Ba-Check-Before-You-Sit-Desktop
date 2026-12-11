package ph.maybidetba.model;

import java.time.LocalDateTime;

public record Review(
        long id,
        long restroomId,
        Long userId,
        String reviewerName,
        int waterPressureRating,
        int cleanlinessRating,
        int poopabilityRating,
        CrowdLevel crowdLevel,
        String fieldNotes,
        String visitedDate,
        LocalDateTime createdAt
) {}
