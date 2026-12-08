package garlic.project.dto;

import java.util.List;

public record ProjectDetailResponse(String key, String label, String spaceId, String myRole, boolean closed,
		List<RoleDto> roles, List<KindDto> kinds, long createdAt, long updatedAt, List<String> repos,
		List<PartPathDto> partPaths) {
}
