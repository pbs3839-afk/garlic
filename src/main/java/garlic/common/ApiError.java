package garlic.common;

import org.springframework.http.HttpStatus;

/**
 * 승인 페이지가 부른 일을 받지 않을 때 던진다. 화면에는 message를 그대로 보여 준다.
 *
 * <p>상태와 코드는 {@link ErrorCode}에서 고르고, message에는 이유와 고치는 방법을 적는다.
 */
public class ApiError extends RuntimeException {

	private final ErrorCode errorCode;

	public ApiError(ErrorCode errorCode, String message) {
		super(message);
		this.errorCode = errorCode;
	}

	public HttpStatus status() {
		return this.errorCode.status();
	}

	public String code() {
		return this.errorCode.code();
	}

	public ErrorCode errorCode() {
		return this.errorCode;
	}

	public static ApiError notFound(String message) {
		return new ApiError(ErrorCode.NOT_FOUND, message);
	}

	public static ApiError invalid(String message) {
		return new ApiError(ErrorCode.INVALID, message);
	}

}
