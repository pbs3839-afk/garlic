package garlic.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import garlic.agentlogin.dto.LiveAgentLoginDto;
import garlic.agentlogin.repository.AgentLoginRepository;
import garlic.agentlogin.service.OAuthRules;
import garlic.login.config.LoginSettings;
import garlic.member.dto.TokenHolderDto;
import garlic.member.repository.MemberRepository;
import garlic.project.repository.ProjectRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class TokenFilter extends OncePerRequestFilter {

	private static final String PREFIX = "/p/";

	private static final Pattern PROJECT_PATH = Pattern.compile("^/p/([a-z0-9][a-z0-9_-]{0,39})(/.*)?$");

	private static final String BEARER = "Bearer ";

	private static final int TOKEN_MAX = 200;

	/** 쓴 때(last_used_at)를 다시 적는 간격. MemberRepository.touch, AgentLoginRepository.touch와 같다. */
	private static final long TOUCH_EVERY = 60_000L;

	private static final Logger log = LoggerFactory.getLogger(TokenFilter.class);

	private final TokenRegistry tokens;

	private final TokenAttempts attempts;

	private final SharedSources shared;

	private final MemberRepository members;

	private final AgentLoginRepository agentLogins;

	private final ProjectRepository projects;

	private final LoginSettings settings;

	private final Clock clock;

	private final RequestLimit limit;

	private final TransactionTemplate reads;

	public TokenFilter(TokenRegistry tokens, TokenAttempts attempts, SharedSources shared, MemberRepository members,
			AgentLoginRepository agentLogins, ProjectRepository projects, LoginSettings settings, Clock clock,
			PlatformTransactionManager transactions, RequestLimit limit) {
		this.limit = limit;
		this.tokens = tokens;
		this.attempts = attempts;
		this.shared = shared;
		this.members = members;
		this.agentLogins = agentLogins;
		this.projects = projects;
		this.settings = settings;
		this.clock = clock;
		// 토큰 찾기와 프로젝트가 열렸는지 보기를 트랜잭션 하나로 묶는다. 요청마다 부르는 곳이라 트랜잭션을 나누면
		// 트랜잭션마다 붙는 문장(SET autocommit, COMMIT)이 그만큼 늘어난다(docs/load-test.md).
		this.reads = new TransactionTemplate(transactions);
		this.reads.setReadOnly(true);
	}

	private record Lookup<T>(T found, boolean open) {
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = path(request);
		return !path.startsWith(PREFIX) && !twisted(path);
	}

	static boolean twisted(String path) {
		return path.contains(";") || path.contains("//") || path.contains("\\") || path.contains("%")
				|| path.contains("/./") || path.contains("/../")
				|| path.endsWith("/.") || path.endsWith("/..");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (twisted(path(request))) {
			refused(request, "bad_path");
			reject(response, HttpServletResponse.SC_BAD_REQUEST, "bad_path", "주소에 쓸 수 없는 글자가 있어요. 주소를 확인하고 다시 보내 주세요.");
			return;
		}
		Matcher matcher = PROJECT_PATH.matcher(path(request));
		if (!matcher.matches()) {
			reject(response, HttpServletResponse.SC_NOT_FOUND, "bad_project_key",
					"프로젝트 키는 영어 소문자, 숫자, -, _ 로 40자까지 쓸 수 있어요. 주소는 /p/프로젝트 키/ 로 시작해 주세요.");
			return;
		}
		String project = matcher.group(1);
		String rest = (matcher.group(2) == null) ? "" : matcher.group(2);

		String source = request.getRemoteAddr();
		boolean counted = !this.shared.shared(source);
		long wait = counted ? this.attempts.blockedSeconds(source) : 0;
		if (wait > 0) {
			response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(wait));
			reject(response, 429, "too_many_attempts", "이 주소에서 틀린 토큰이 여러 번 와서 잠시 막았어요. " + ((wait + 59) / 60)
					+ "분 뒤에 다시 보내 주세요. 그 전에 환경 변수나 입력한 토큰이 맞는지 확인해 주세요.");
			return;
		}

		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(request, project, null));
			refused(request, "token_missing");
			reject(response, HttpServletResponse.SC_UNAUTHORIZED, "token_missing",
					"토큰이 없어요. Authorization 헤더에 'Bearer 개인 토큰'을 넣어 주세요.");
			return;
		}
		String token = header.substring(BEARER.length()).trim();
		if (token.startsWith(OAuthRules.ACCESS_PREFIX)) {
			byAgentLogin(request, response, chain, project, rest, token, counted ? source : null);
			return;
		}
		Lookup<TokenRegistry.Found> lookup = (token.length() > TOKEN_MAX)
				? new Lookup<>(new TokenRegistry.Found(Optional.empty(), false), false)
				: this.reads.execute(tx -> {
					TokenRegistry.Found registered = this.tokens.find(project, token);
					return new Lookup<>(registered, registered.member().isPresent() && this.projects.open(project));
				});
		TokenRegistry.Found found = lookup.found();
		Optional<TokenHolderDto> member = found.member();
		if (member.isEmpty() && !found.elsewhere()) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(request, project, "invalid_token"));
			refused(request, "token_invalid");
			// 폐기된 토큰처럼 서버가 아는 값은 세지 않는다. 로그인 토큰의 knownAccess와 같은 기준이다.
			boolean known = token.length() <= TOKEN_MAX && this.tokens.known(token);
			if (counted && !known && this.attempts.failed(source)) {
				log.warn("토큰을 여러 번 틀린 곳을 막기 시작: 보낸 곳={}", source);
			}
			reject(response, HttpServletResponse.SC_UNAUTHORIZED, "token_invalid",
					"토큰이 틀렸거나 폐기됐어요. 환경 변수에 넣은 토큰을 확인하고, 맞다면 프로젝트 주인에게 다시 발급해 달라고 말해 주세요.");
			return;
		}
		if (member.isEmpty()) {
			refused(request, "project_not_allowed");
			reject(response, HttpServletResponse.SC_FORBIDDEN, "project_not_allowed",
					"이 토큰으로는 프로젝트 '" + project + "'에 들어갈 수 없어요. 주소의 프로젝트 키를 확인해 주세요.");
			return;
		}

		if (closed(request, response, project, lookup.open())) {
			return;
		}
		if (tooMany(request, response, "member:" + member.get().id())) {
			return;
		}
		request.setAttribute(Caller.KEY, new Caller(member.get().name(), project));
		touch(member.get());
		chain.doFilter(request, response);
	}

	private boolean closed(HttpServletRequest request, HttpServletResponse response, String project, boolean open)
			throws IOException {
		if (open) {
			return false;
		}
		refused(request, "project_closed");
		reject(response, HttpServletResponse.SC_NOT_FOUND, "not_found", "프로젝트 '" + project
				+ "'를 찾지 못했어요. 닫혔거나 없는 프로젝트예요. 주소의 키를 확인하거나 프로젝트 주인에게 물어 주세요.");
		return true;
	}

	/** 토큰 하나의 분당 요청 수 한도(RequestLimit)를 넘었으면 429로 거절한다. */
	private boolean tooMany(HttpServletRequest request, HttpServletResponse response, String token) throws IOException {
		long wait = this.limit.take(token);
		if (wait == 0) {
			return false;
		}
		// 거절마다 로그를 남기지 않는다. 폭주하는 에이전트 하나가 로그를 채울 수 있다.
		response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(wait));
		reject(response, 429, "too_many_requests", "이 토큰으로 1분에 보낼 수 있는 요청 수(" + this.limit.perMinute() + "번)를 넘었어요. "
				+ wait + "초 뒤에 다시 보내 주세요. 같은 호출을 되풀이하고 있지 않은지 봐 주세요.");
		return true;
	}

	private void byAgentLogin(HttpServletRequest request, HttpServletResponse response, FilterChain chain,
			String project, String rest, String token, String source) throws IOException, ServletException {
		long now = this.clock.millis();
		Lookup<Optional<LiveAgentLoginDto>> lookup = (token.length() > TOKEN_MAX) ? new Lookup<>(Optional.empty(), false)
				: this.reads.execute(tx -> {
					Optional<LiveAgentLoginDto> found = this.agentLogins.findByAccess(Tokens.hash(token), now);
					return new Lookup<>(found,
							found.filter(login -> login.project().equals(project)).isPresent() && this.projects.open(project));
				});
		Optional<LiveAgentLoginDto> live = lookup.found();
		if (live.isEmpty()) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(request, project, "invalid_token"));
			refused(request, "login_token_invalid");
			boolean known = token.length() <= TOKEN_MAX && this.agentLogins.knownAccess(Tokens.hash(token));
			if (!known && source != null && this.attempts.failed(source)) {
				log.warn("토큰을 여러 번 틀린 곳을 막기 시작: 보낸 곳={}", source);
			}
			reject(response, HttpServletResponse.SC_UNAUTHORIZED, "token_invalid",
					"로그인 토큰이 끝났거나 끊겼어요. 에이전트에서 /mcp를 열어 Garlic에 다시 로그인해 주세요.");
			return;
		}
		if (!live.get().project().equals(project)) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(request, project, "invalid_token"));
			refused(request, "login_token_other_project");
			reject(response, HttpServletResponse.SC_UNAUTHORIZED, "token_invalid",
					"이 로그인 토큰은 다른 프로젝트에 붙인 것이에요. 이 프로젝트의 MCP 주소로 다시 로그인해 주세요.");
			return;
		}
		if (OAuthRules.CLAIMS.equals(live.get().scope()) && !rest.equals("/claims/check") && !rest.equals("/claims/news")) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"insufficient_scope\", scope=\"" + OAuthRules.MCP
					+ "\", resource_metadata=\"" + OAuthRules.resourceMetadata(this.settings.origin(request), project) + "\"");
			refused(request, "insufficient_scope");
			reject(response, HttpServletResponse.SC_FORBIDDEN, "insufficient_scope",
					"이 토큰은 훅의 경로 확인과 프로젝트 소식만 열 수 있어요. MCP는 에이전트에서 /mcp로 로그인해 붙여 주세요.");
			return;
		}
		if (closed(request, response, project, lookup.open())) {
			return;
		}
		if (tooMany(request, response, "login:" + live.get().id())) {
			return;
		}
		request.setAttribute(Caller.KEY, new Caller(live.get().name(), project));
		if (due(live.get().lastUsedAt(), now)) {
			try {
				this.agentLogins.touch(live.get().id(), now);
			}
			catch (RuntimeException e) {
				log.warn("로그인 토큰을 쓴 때를 적지 못했다: {}", e.getClass().getSimpleName());
			}
		}
		chain.doFilter(request, response);
	}

	private String challenge(HttpServletRequest request, String project, String error) {
		return "Bearer realm=\"garlic\", resource_metadata=\""
				+ OAuthRules.resourceMetadata(this.settings.origin(request), project) + "\", scope=\"" + OAuthRules.MCP + "\""
				+ ((error == null) ? "" : ", error=\"" + error + "\"");
	}

	/** 쓴 때를 적은 지 1분이 지났을 때만 DB에 적는다. 적을 것이 없는 UPDATE도 문장과 트랜잭션을 하나 쓴다. */
	private static boolean due(Long lastUsedAt, long now) {
		return lastUsedAt == null || lastUsedAt < now - TOUCH_EVERY;
	}

	private void touch(TokenHolderDto member) {
		long now = this.clock.millis();
		if (!due(member.lastUsedAt(), now)) {
			return;
		}
		try {
			this.members.touch(member.id(), now);
		}
		catch (RuntimeException e) {
			log.warn("토큰을 쓴 때를 적지 못했다: {}", e.getClass().getSimpleName());
		}
	}

	private static void refused(HttpServletRequest request, String why) {
		log.warn("토큰 확인에서 거절: {} {} 이유={} 보낸 곳={}", request.getMethod(), path(request), why,
				request.getRemoteAddr());
	}

	private static String path(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}

	public static void reject(HttpServletResponse response, int status, String error, String message)
			throws IOException {
		response.setStatus(status);
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write("{\"error\":\"" + error + "\",\"message\":\"" + message + "\"}");
	}

}
