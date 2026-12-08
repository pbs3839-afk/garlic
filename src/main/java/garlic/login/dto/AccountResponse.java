package garlic.login.dto;

import java.util.List;

import garlic.project.dto.ProjectSummaryResponse;

public record AccountResponse(MeResponse me, List<SpaceResponse> spaces, List<ProjectSummaryResponse> projects, String csrf) {
}
