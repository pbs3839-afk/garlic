package garlic.task.dto;

import java.util.List;

public record TaskListResponse(String me, boolean canManage, List<TaskResponse> tasks) {
}
