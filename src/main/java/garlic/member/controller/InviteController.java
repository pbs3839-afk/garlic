package garlic.member.controller;

import jakarta.servlet.http.HttpServletRequest;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.login.service.SessionService;
import garlic.member.dto.InviteViewResponse;
import garlic.member.service.InviteService;
import garlic.project.dto.ProjectSummaryResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
public class InviteController {

	private final InviteService service;

	public InviteController(InviteService service) {
		this.service = service;
	}

	// 받은 초대의 프로젝트와 역할을 보여 준다.
	@GetMapping("/api/invite")
	public InviteViewResponse invite(@RequestAttribute(SignedIn.KEY) SignedIn me, HttpServletRequest request) {
		return this.service.invite(me, held(request));
	}

	// 받은 초대를 수락하고 프로젝트에 들어간다.
	@PostMapping("/api/invite/accept")
	public ResponseEntity<ProjectSummaryResponse> accept(@RequestAttribute(SignedIn.KEY) SignedIn me,
			HttpServletRequest request) {
		ProjectSummaryResponse summary = this.service.accept(me, held(request));
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.INVITE_COOKIE, "", 0))
			.body(summary);
	}

	private static String held(HttpServletRequest request) {
		return SessionService.cookie(request, SessionService.INVITE_COOKIE).orElse(null);
	}

}
