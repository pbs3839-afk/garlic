package garlic.login.controller;

import garlic.common.ApiErrors;
import garlic.login.dto.AccountResponse;
import garlic.login.dto.SignedIn;
import garlic.login.service.AccountService;
import garlic.login.service.MeService;
import garlic.login.service.SessionService;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
public class MeController {

	private final MeService service;

	private final AccountService accounts;

	public MeController(MeService service, AccountService accounts) {
		this.service = service;
		this.accounts = accounts;
	}

	// 로그인한 사람의 계정과 속한 프로젝트를 준다.
	@GetMapping("/api/me")
	public AccountResponse me(@RequestAttribute(SignedIn.KEY) SignedIn me) {
		return this.service.me(me);
	}

	// 탈퇴한다. 계정을 가리고 모든 자리, 세션, 에이전트 연결을 끊는다.
	@PostMapping("/api/me/leave")
	public ResponseEntity<Void> leave(@RequestAttribute(SignedIn.KEY) SignedIn me) {
		this.accounts.leave(me);
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.COOKIE, "", 0))
			.build();
	}

}
