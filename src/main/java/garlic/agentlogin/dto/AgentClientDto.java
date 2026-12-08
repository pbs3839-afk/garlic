package garlic.agentlogin.dto;

import java.util.List;

public record AgentClientDto(String clientId, String name, List<String> redirectUris, long createdAt, long lastUsedAt) {
}
