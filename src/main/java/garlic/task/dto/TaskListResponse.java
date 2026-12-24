package garlic.task.dto;

import java.util.List;

/** total은 조건에 맞는 할 일의 전체 수다. tasks는 한도까지만 담으니 둘이 다르면 잘린 것이다. */
public record TaskListResponse(String me, boolean canManage, List<String> people, int total, List<TaskResponse> tasks) {
}
