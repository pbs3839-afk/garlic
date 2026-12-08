package garlic.project.dto;

import java.util.List;

public record ProjectEditRequest(String label, List<RoleEditRequest> roles, List<KindEditRequest> kinds, Long updatedAt,
		List<String> repos, List<PartPathDto> partPaths) {
}
