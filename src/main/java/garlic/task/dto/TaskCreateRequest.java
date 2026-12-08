package garlic.task.dto;

public record TaskCreateRequest(String title, String body, String role, String startOn, String dueOn) {
}
