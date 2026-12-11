package garlic.task.dto;

/** 신호가 끊긴 맡은 일. updatedAt은 읽은 때의 값이라 풀 때 그 사이 바뀌었는지 본다. */
public record TaskStaleDto(String project, long taskId, long updatedAt) {
}
