package garlic.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 로그인한 사람이 부르는 주소의 거절을 승인 주소와 같은 모양({ "error", "message" })으로 돌려준다. 화면은 message를 그대로 보여 준다.
 * <p>{@link Applies}를 붙인 컨트롤러에만 씌운다. 컨트롤러가 기능 폴더 여러 곳에 있어서 패키지로 고르지 않는다.
 */
@RestControllerAdvice(annotations = ApiErrors.Applies.class)
public class ApiErrors {

	/** 이 컨트롤러의 거절을 {@link ApiErrors}의 모양으로 돌려준다. 로그인한 사람이 부르는 새 컨트롤러에는 꼭 붙인다. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.TYPE)
	public @interface Applies {
	}

	private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

	@ExceptionHandler(ApiError.class)
	ResponseEntity<Map<String, String>> apiError(ApiError error) {
		return ResponseEntity.status(error.status()).body(Map.of("error", error.code(), "message", error.getMessage()));
	}

	@ExceptionHandler(Rejection.class)
	ResponseEntity<Map<String, String>> rejection(Rejection rejection) {
		return ResponseEntity.badRequest().body(Map.of("error", "invalid", "message", rejection.reason()));
	}

	/** 로그인 확인을 거치지 않은 요청. 누구인지 모르니 받지 않는다. */
	@ExceptionHandler(ServletRequestBindingException.class)
	ResponseEntity<Map<String, String>> unidentified(ServletRequestBindingException e) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
			.body(Map.of("error", "login_required", "message", "로그인이 필요해요. 다시 로그인해 주세요."));
	}

	@ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class })
	ResponseEntity<Map<String, String>> unreadable(Exception e) {
		return ResponseEntity.badRequest().body(Map.of("error", "invalid", "message", "요청을 읽지 못했어요. 화면을 새로 고쳐 다시 해 주세요."));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Map<String, String>> unexpected(Exception e) {
		// 지원하지 않는 Content-Type(415)이나 메서드(405)처럼 Spring이 상태를 정해 둔 요청 오류는 그 상태로 돌려준다.
		if (e instanceof ErrorResponse spring && spring.getStatusCode().is4xxClientError()) {
			log.warn("계정 API에서 받지 않은 요청: {} {}", spring.getStatusCode().value(), e.getClass().getSimpleName());
			return ResponseEntity.status(spring.getStatusCode())
				.headers(spring.getHeaders())
				.body(Map.of("error", "invalid", "message", "요청을 받지 못했어요. 화면을 새로 고쳐 다시 해 주세요."));
		}
		log.error("계정 API에서 예상하지 못한 오류", e);
		return ResponseEntity.internalServerError()
			.body(Map.of("error", "server_error", "message", "서버에서 문제가 생겼어요. 서버 로그를 확인해 주세요."));
	}

}
