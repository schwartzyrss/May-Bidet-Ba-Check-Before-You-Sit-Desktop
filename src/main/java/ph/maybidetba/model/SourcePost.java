package ph.maybidetba.model;

import java.time.LocalDateTime;

public record SourcePost(
        long id,
        String postHash,
        Long restroomId,
        String sourceUrl,
        String postDate,
        String rawText,
        String extractionConfidence,
        boolean needsManualReview,
        LocalDateTime ingestedAt
) {
}
