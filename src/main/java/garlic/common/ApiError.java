package garlic.common;

import org.springframework.http.HttpStatus;

/**
 * 승인 페이지가 부른 일을 받지 않을 때 던진다. 화면에는 message를 그대로 보여 준다.
 */
public class ApiError extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	public ApiError(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus status() {
		return this.status;
	}

	public String code() {
		return this.code;
	}

	public static ApiError notFound(String message) {
		return new ApiError(HttpStatus.NOT_FOUND, "not_found", message);
	}

	public static ApiError invalid(String message) {
		return new ApiError(HttpStatus.BAD_REQUEST, "invalid", message);
	}

	public static ApiError forbidden(String code, String message) {
		return new ApiError(HttpStatus.FORBIDDEN, code, message);
	}

	public static ApiError conflict(String code, String message) {
		return new ApiError(HttpStatus.CONFLICT, code, message);
	}

}
