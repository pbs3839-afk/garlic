package garlic.project.dto;

import java.util.List;

public record TemplateResponse(String id, String label, String about, List<RoleDto> roles, List<KindDto> kinds) {
}
