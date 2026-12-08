package garlic.member.dto;

import java.util.List;

public record PersonResponse(long id, String name, String email, String role, String status,
		List<AgentTokenResponse> tokens, long since) {
}
