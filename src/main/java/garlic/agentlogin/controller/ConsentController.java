package garlic.agentlogin.controller;

import jakarta.servlet.http.HttpServletRequest;

import garlic.agentlogin.dto.ConsentRedirectResponse;
import garlic.agentlogin.dto.ConsentViewResponse;
import garlic.agentlogin.service.ConsentService;
import garlic.common.ApiErrors;
import garlic.login.config.LoginSettings;
import garlic.login.dto.SignedIn;
import garlic.login.service.SessionService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
public class ConsentController {

	private final ConsentService service;

	private final LoginSettings settings;

	public ConsentController(ConsentService service, LoginSettings settings) {
		this.service = service;
		this.settings = settings;
	}

	// 에이전트 로그인 요청의 내용을 승인 화면에 보여 준다.
	@GetMapping("/api/agent-login/requests/{id}")
	public ConsentViewResponse view(HttpServletRequest http, @RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String id) {
		return this.service.view(me, id, browser(http), http.getRemoteAddr());
	}

	// 에이전트 로그인 요청을 승인하고 에이전트로 돌려보낼 주소를 준다.
	@PostMapping("/api/agent-login/requests/{id}/approve")
	public ConsentRedirectResponse approve(HttpServletRequest http, @RequestAttribute(SignedIn.KEY) SignedIn me,
			@PathVariable String id) {
		return this.service.approve(me, id, browser(http), http.getRemoteAddr(), this.settings.origin(http));
	}

	// 에이전트 로그인 요청을 거절하고 에이전트로 돌려보낼 주소를 준다.
	@PostMapping("/api/agent-login/requests/{id}/deny")
	public ConsentRedirectResponse deny(HttpServletRequest http, @RequestAttribute(SignedIn.KEY) SignedIn me,
			@PathVariable String id) {
		return this.service.deny(id, browser(http), http.getRemoteAddr(), this.settings.origin(http));
	}

	private static String browser(HttpServletRequest http) {
		return SessionService.cookie(http, AuthorizeController.BROWSER_COOKIE).orElse("");
	}

}
