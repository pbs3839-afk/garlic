package garlic.task.dto;

import java.util.List;

public record TaskListResponse(String me, boolean canManage, List<String> people, List<TaskResponse> tasks) {
}
