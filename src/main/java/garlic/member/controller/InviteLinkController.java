package garlic.member.controller;

import java.time.Clock;

import jakarta.servlet.http.HttpServletRequest;

import garlic.auth.TokenAttempts;
import garlic.common.ApiErrors;
import garlic.login.service.LoginPages;
import garlic.login.service.SessionService;
import garlic.member.dto.InviteDto;
import garlic.member.service.InviteService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
public class InviteLinkController {

	public static final String PATH = "/invite/";

	private static final Logger log = LoggerFactory.getLogger(InviteLinkController.class);

	private static final long HOLD_SECONDS = 24 * 3600;

	private final InviteService invites;

	private final TokenAttempts attempts;

	private final Clock clock;

	public InviteLinkController(InviteService invites, TokenAttempts attempts, Clock clock) {
		this.invites = invites;
		this.attempts = attempts;
		this.clock = clock;
	}

	// 초대 링크를 열면 초대 값을 쿠키에 담고 초대 화면으로 보낸다.
	@GetMapping(PATH + "{value}")
	public ResponseEntity<String> open(HttpServletRequest request, @PathVariable String value) {
		String source = request.getRemoteAddr();
		long wait = this.attempts.blockedSeconds(source);
		if (wait > 0) {
			return LoginPages.message(HttpStatus.TOO_MANY_REQUESTS, "잠시 막았어요",
					"이 주소에서 틀린 값이 여러 번 와서 잠시 막았어요. " + ((wait + 59) / 60) + "분 뒤에 다시 열어 주세요.");
		}
		InviteDto invite = this.invites.find(value).orElse(null);
		if (invite == null) {
			log.warn("모르는 초대 링크: 보낸 곳={}", source);
			if (this.attempts.failed(request)) {
				log.warn("틀린 값을 여러 번 보낸 곳을 막기 시작: 보낸 곳={}", source);
			}
			return LoginPages.message(HttpStatus.NOT_FOUND, "초대를 찾지 못했어요", "링크가 틀렸어요. 받은 링크를 그대로 열었는지 확인해 주세요.");
		}
		if (!invite.open(this.clock.millis())) {
			return LoginPages.message(HttpStatus.GONE, "끝난 초대예요", "이 초대는 이미 쓰였거나, 취소됐거나, 기한이 지났어요. 주인에게 다시 초대해 달라고 말해 주세요.");
		}
		return ResponseEntity.status(HttpStatus.SEE_OTHER)
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.INVITE_COOKIE, value, HOLD_SECONDS))
			.header(HttpHeaders.LOCATION, "/invite")
			.cacheControl(CacheControl.noStore())
			.build();
	}

}
