package garlic.agentlogin.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** OAuth 규격의 error 값으로 답하는 거절. 웹 화면의 거절은 ApiError가 따로 있다. */
public class OAuthError extends RuntimeException {

	private final HttpStatus status;

	private final String error;

	public OAuthError(HttpStatus status, String error, String description) {
		super(description);
		this.status = status;
		this.error = error;
	}

	public static OAuthError invalidRequest(String description) {
		return new OAuthError(HttpStatus.BAD_REQUEST, "invalid_request", description);
	}

	public static OAuthError invalidGrant(String description) {
		return new OAuthError(HttpStatus.BAD_REQUEST, "invalid_grant", description);
	}

	public static OAuthError invalidClient(String description) {
		return new OAuthError(HttpStatus.UNAUTHORIZED, "invalid_client", description);
	}

	public static OAuthError invalidRedirectUri(String description) {
		return new OAuthError(HttpStatus.BAD_REQUEST, "invalid_redirect_uri", description);
	}

	public static OAuthError invalidClientMetadata(String description) {
		return new OAuthError(HttpStatus.BAD_REQUEST, "invalid_client_metadata", description);
	}

	public String error() {
		return this.error;
	}

	/** 규격대로 error와 error_description을 담은 답. 캐시에 남기지 않는다. */
	public ResponseEntity<Map<String, Object>> response() {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("error", this.error);
		body.put("error_description", getMessage());
		return ResponseEntity.status(this.status)
			.cacheControl(CacheControl.noStore())
			.header("Pragma", "no-cache")
			.body(body);
	}

}
