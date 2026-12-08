package garlic.agentlogin.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import garlic.agentlogin.service.OAuthRules;
import garlic.login.config.LoginSettings;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OAuthMetadataController {

	private final LoginSettings settings;

	public OAuthMetadataController(LoginSettings settings) {
		this.settings = settings;
	}

	// 프로젝트 MCP 주소가 어느 OAuth 서버로 로그인하는지 알려 준다(보호 자원 메타데이터).
	@GetMapping("/.well-known/oauth-protected-resource/p/{project}/mcp")
	public ResponseEntity<Map<String, Object>> resource(HttpServletRequest request, @PathVariable String project) {
		if (!OAuthRules.projectKey(project)) {
			return ResponseEntity.notFound().build();
		}
		String issuer = this.settings.origin(request);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("resource", OAuthRules.resource(issuer, project));
		body.put("authorization_servers", List.of(issuer));
		body.put("scopes_supported", List.of(OAuthRules.MCP));
		body.put("bearer_methods_supported", List.of("header"));
		body.put("resource_name", "Garlic " + project);
		return ResponseEntity.ok(body);
	}

	// OAuth 서버의 주소와 지원 방식을 알려 준다(인가 서버 메타데이터).
	@GetMapping("/.well-known/oauth-authorization-server")
	public Map<String, Object> server(HttpServletRequest request) {
		String issuer = this.settings.origin(request);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("issuer", issuer);
		body.put("authorization_endpoint", issuer + "/oauth/authorize");
		body.put("token_endpoint", issuer + "/oauth/token");
		body.put("registration_endpoint", issuer + "/oauth/register");
		body.put("revocation_endpoint", issuer + "/oauth/revoke");
		body.put("response_types_supported", List.of("code"));
		body.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
		body.put("code_challenge_methods_supported", List.of("S256"));
		body.put("token_endpoint_auth_methods_supported", List.of("none"));
		body.put("revocation_endpoint_auth_methods_supported", List.of("none"));
		body.put("scopes_supported", List.of(OAuthRules.MCP, OAuthRules.CLAIMS));
		body.put("authorization_response_iss_parameter_supported", true);
		body.put("client_id_metadata_document_supported", false);
		return body;
	}

}
