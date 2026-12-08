package garlic.project.dto;

public record ProjectHistoryDto(long id, String target, String key, String changedBy, String snapshot, long changedAt) {
}
