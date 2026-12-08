package garlic.claim.dto;

public record ClaimFinishedDto(long id, String owner, String branch, String reason, long releasedAt, String area) {
}
