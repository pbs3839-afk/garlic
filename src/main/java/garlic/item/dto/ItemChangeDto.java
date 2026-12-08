package garlic.item.dto;

public record ItemChangeDto(String change, String changedBy, String via, long changedAt) {
}
