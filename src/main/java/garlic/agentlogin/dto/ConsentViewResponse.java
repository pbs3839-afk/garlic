package garlic.agentlogin.dto;

public record ConsentViewResponse(String clientName, String redirectHost, String redirectUri, String project, String projectLabel, String scope,
		String name, String role, int logins, int loginLimit, long expiresAt, String hostedService, boolean needsStart) {
}
