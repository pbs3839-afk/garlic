package garlic.claim.controller;

import java.util.Map;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimCheckRequest;
import garlic.claim.dto.ClaimCheckResponse;
import garlic.claim.service.ClaimCheckService;
import garlic.common.Rejection;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/p/{project}/claims")
public class ClaimCheckController {

	private static final Logger log = LoggerFactory.getLogger(ClaimCheckController.class);

	private final ClaimCheckService service;

	public ClaimCheckController(ClaimCheckService service) {
		this.service = service;
	}

	// 파일을 고치기 전에 그 경로가 남의 작업 중 영역과 겹치는지 플러그인 훅에 알려 준다.
	@PostMapping("/check")
	public ClaimCheckResponse check(@RequestAttribute(Caller.KEY) Caller caller, @RequestBody ClaimCheckRequest check) {
		return this.service.check(caller, check);
	}

	@ExceptionHandler(Rejection.class)
	ResponseEntity<Map<String, String>> rejection(Rejection rejection) {
		return ResponseEntity.badRequest()
			.body(Map.of("error", "invalid", "message", rejection.reason() + " " + rejection.fix()));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<Map<String, String>> unreadable(Exception e) {
		return ResponseEntity.badRequest()
			.body(Map.of("error", "invalid", "message", "요청을 읽지 못했다. 본문에 JSON으로 path와 branch를 보낸다."));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Map<String, String>> unexpected(Exception e) {
		log.error("경로 확인 주소에서 예상하지 못한 오류", e);
		return ResponseEntity.internalServerError()
			.body(Map.of("error", "server_error", "message", "서버에서 문제가 생겼다. 서버 로그를 확인한다."));
	}

}
