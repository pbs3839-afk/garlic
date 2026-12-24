package garlic.agentlogin.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.ConsentRedirectResponse;
import garlic.agentlogin.dto.ConsentViewResponse;
import garlic.agentlogin.dto.IssuedCodeDto;
import garlic.agentlogin.dto.PendingRequestDto;
import garlic.agentlogin.repository.AgentLoginRepository;
import garlic.auth.Tokens;
import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.login.dto.SignedIn;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

/** 에이전트를 붙일지 묻는 동의 화면. 로그인 요청을 연 바로 그 브라우저에서만 답할 수 있다. */
@Service
public class ConsentService {

	private static final Logger log = LoggerFactory.getLogger(ConsentService.class);

	private final PendingRequests pending;

	private final IssuedCodes codes;

	private final AgentLoginRepository logins;

	private final SeatRepository people;

	private final HostedStarts hostedStarts;

	private final CimdClients cimd;

	private final Clock clock;

	public ConsentService(PendingRequests pending, IssuedCodes codes, AgentLoginRepository logins, SeatRepository people,
			HostedStarts hostedStarts, CimdClients cimd, Clock clock) {
		this.pending = pending;
		this.codes = codes;
		this.logins = logins;
		this.people = people;
		this.hostedStarts = hostedStarts;
		this.cimd = cimd;
		this.clock = clock;
	}

	/**
	 * 동의 화면에 보일 것을 준다.
	 *
	 * @param me 로그인한 사람
	 * @param id 로그인 요청 번호
	 * @param browser 요청을 연 브라우저의 쿠키 값
	 * @param remoteAddr 로그에 적을 주소
	 * @return 프로그램, 돌아갈 곳, 프로젝트, 범위, 내 자리
	 * @throws ApiError 요청이 없거나 끝났거나, 다른 브라우저이거나, 자리가 없을 때
	 */
	public ConsentViewResponse view(SignedIn me, String id, String browser, String remoteAddr) {
		PendingRequestDto request = find(id, browser, remoteAddr);
		SeatDto seat = seat(request, me);
		long now = this.clock.millis();
		return new ConsentViewResponse(request.clientName(), OAuthRules.redirectHost(request.redirectUri()), request.redirectUri(),
				request.project(),
				this.logins.projectLabel(request.project()).orElse(request.project()), request.scope(), seat.name(),
				seat.role(), this.logins.liveCount(request.project(), me.userId(), now), OAuthRules.MAX_LOGINS,
				request.expiresAt(), HostedService.ofRedirect(request.redirectUri()).map(HostedService::key).orElse(null),
				needsStart(request, me));
	}

	/**
	 * 붙이기에 동의한다. 1분짜리 인증 코드를 만들어 프로그램으로 돌려보낸다.
	 *
	 * @param me 로그인한 사람
	 * @param id 로그인 요청 번호
	 * @param browser 요청을 연 브라우저의 쿠키 값
	 * @param remoteAddr 로그에 적을 주소
	 * @param issuer 이 서버의 주소
	 * @return 코드를 실은 돌아갈 주소
	 * @throws ApiError 요청이 없거나, 자리가 없거나, 연결이 한도에 닿았거나, 연결 시작을 누르지 않은 바깥 서비스일 때
	 */
	public ConsentRedirectResponse approve(SignedIn me, String id, String browser, String remoteAddr, String issuer) {
		PendingRequestDto request = find(id, browser, remoteAddr);
		seat(request, me);
		long now = this.clock.millis();
		if (this.logins.liveCount(request.project(), me.userId(), now) >= OAuthRules.MAX_LOGINS) {
			throw new ApiError(ErrorCode.TOO_MANY_LOGINS, "이 프로젝트에 붙인 에이전트가 " + OAuthRules.MAX_LOGINS
					+ "개라서 더 붙일 수 없어요. 에이전트 연결 화면에서 안 쓰는 연결을 끊고 다시 해 주세요.");
		}
		// 남이 보낸 링크로 붙는 것을 막으려고, 내가 시작한 연결인지 본다
		Optional<HostedService> hosted = HostedService.ofRedirect(request.redirectUri());
		if (hosted.isPresent() && !this.hostedStarts.take(me.userId(), request.project(), hosted.get(), request.createdAt())) {
			throw notStarted(hosted.get());
		}
		// 요청은 한 번만 쓴다
		request = this.pending.take(id).orElseThrow(ConsentService::gone);
		this.cimd.remember(request.clientId(), request.clientName(), request.redirectUri(), now);
		String code = Tokens.random();
		IssuedCodeDto bound = new IssuedCodeDto(request.clientId(), request.redirectUri(), request.codeChallenge(),
				request.project(), me.userId(), request.scope(), now + IssuedCodes.LIFE);
		if (!this.codes.put(Tokens.hash(code), bound)) {
			throw new ApiError(ErrorCode.LOGIN_BUSY, "지금 로그인이 몰려 있어요. 몇 분 뒤에 에이전트에서 다시 로그인해 주세요.");
		}
		log.info("에이전트 붙이기 동의: 프로젝트={} 사람={} 범위={}", request.project(), me.userId(), request.scope());
		Map<String, String> params = new LinkedHashMap<>();
		params.put("code", code);
		params.put("state", request.state());
		params.put("iss", issuer);
		return new ConsentRedirectResponse(OAuthRules.withParams(request.redirectUri(), params));
	}

	/**
	 * 붙이기를 거절하고, 거절했다고 프로그램에 알린다.
	 *
	 * @param id 로그인 요청 번호
	 * @param browser 요청을 연 브라우저의 쿠키 값
	 * @param remoteAddr 로그에 적을 주소
	 * @param issuer 이 서버의 주소
	 * @return access_denied를 실은 돌아갈 주소
	 * @throws ApiError 요청이 없거나 끝났거나, 다른 브라우저일 때
	 */
	public ConsentRedirectResponse deny(String id, String browser, String remoteAddr, String issuer) {
		find(id, browser, remoteAddr);
		PendingRequestDto request = this.pending.take(id).orElseThrow(ConsentService::gone);
		Map<String, String> params = new LinkedHashMap<>();
		params.put("error", "access_denied");
		params.put("error_description", "사람이 붙이기를 거절했어요.");
		params.put("state", request.state());
		params.put("iss", issuer);
		return new ConsentRedirectResponse(OAuthRules.withParams(request.redirectUri(), params));
	}

	private boolean needsStart(PendingRequestDto request, SignedIn me) {
		return HostedService.ofRedirect(request.redirectUri())
			.filter(service -> !this.hostedStarts.ready(me.userId(), request.project(), service, request.createdAt()))
			.isPresent();
	}

	private static ApiError notStarted(HostedService service) {
		String label = service.label();
		return new ApiError(ErrorCode.HOSTED_NOT_STARTED, label + " 연결은 에이전트 연결 화면에서 '" + label + " 연결 시작'을 누른 뒤 10분 안에 "
				+ label + "에서 시작한 로그인만 붙일 수 있어요. 직접 시작했다면 이 화면은 거절하고, '" + label + " 연결 시작'을 누른 다음 "
				+ service.place() + "에서 다시 연결해 주세요. 받은 링크를 다시 열지 마세요.");
	}

	private PendingRequestDto find(String id, String browser, String remoteAddr) {
		PendingRequestDto request = this.pending.peek(id).orElseThrow(ConsentService::gone);
		if (!MessageDigest.isEqual(Tokens.hash(browser).getBytes(StandardCharsets.US_ASCII),
				request.browserHash().getBytes(StandardCharsets.US_ASCII))) {
			log.warn("로그인 요청을 연 브라우저가 아닌 곳에서 동의하려 함: 사람={}", remoteAddr);
			throw gone();
		}
		return request;
	}

	private SeatDto seat(PendingRequestDto request, SignedIn me) {
		return this.people.seat(request.project(), me.userId())
			.filter(SeatDto::active)
			.orElseThrow(() -> new ApiError(ErrorCode.NOT_MEMBER, "프로젝트 '" + request.project()
					+ "'에 자리가 없어서 에이전트를 붙일 수 없어요. 프로젝트 주인에게 초대를 받거나, 에이전트의 MCP 주소를 확인해 주세요."));
	}

	private static ApiError gone() {
		return ApiError.notFound("로그인 요청을 찾지 못했어요. 10분이 지났거나 이미 처리했어요. 에이전트에서 다시 로그인해 주세요.");
	}

}
