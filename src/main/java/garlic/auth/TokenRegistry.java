package garlic.auth;

import java.util.List;
import java.util.Optional;

import garlic.agentlogin.dto.LiveAgentLoginDto;

import garlic.member.dto.TokenHolderDto;
import garlic.member.repository.MemberRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class TokenRegistry {

	private static final Logger log = LoggerFactory.getLogger(TokenRegistry.class);

	/** open은 토큰의 프로젝트가 닫히지 않았는지다. 토큰을 찾지 못하면 false다. */
	public record Found(Optional<TokenHolderDto> member, boolean elsewhere, boolean open) {
	}

	/** 로그인 토큰과 그 토큰을 붙인 프로젝트가 닫히지 않았는지. */
	public record FoundLogin(Optional<LiveAgentLoginDto> login, boolean open) {
	}

	private final MemberRepository members;

	private final JdbcTemplate jdbc;

	public TokenRegistry(MemberRepository members, JdbcTemplate jdbc, @Value("${GARLIC_TOKENS:}") String oldMemberTokens,
			@Value("${GARLIC_ADMIN_TOKENS:}") String oldAdminTokens) {
		this.members = members;
		this.jdbc = jdbc;
		if (!oldMemberTokens.isBlank() || !oldAdminTokens.isBlank()) {
			log.warn("환경 변수 GARLIC_TOKENS와 GARLIC_ADMIN_TOKENS는 이제 읽지 않는다. 토큰은 DB에 있다. "
					+ "환경 변수에서 지우고, 그 토큰들은 더 이상 쓰지 않는다.");
		}
	}

	/**
	 * 개인 토큰을 찾는다. 요청마다 부르는 곳이라 트랜잭션을 열지 않고 문장 하나로 토큰과 프로젝트가 열렸는지를 함께 읽는다.
	 * 트랜잭션을 열면 SET autocommit 두 문장과 COMMIT이 더 붙는다(docs/load-test.md).
	 */
	public Found find(String project, String token) {
		String hash = Tokens.hash(token);
		List<Found> rows = this.jdbc.query("""
				SELECT m.id, m.name, m.last_used_at, p.`key` IS NOT NULL AS open
				FROM members m
				LEFT JOIN projects p ON p.`key` = m.project AND p.closed_at IS NULL
				WHERE m.project = ? AND m.token_hash = ? AND m.status = 'active' AND m.kind = 'member'
				LIMIT 1
				""", (row, n) -> new Found(Optional.of(new TokenHolderDto(row.getLong("id"), row.getString("name"),
				row.getObject("last_used_at", Long.class))), false, row.getBoolean("open")), project, hash);
		if (!rows.isEmpty()) {
			return rows.get(0);
		}
		return new Found(Optional.empty(), this.members.liveAgentSomewhere(hash), false);
	}

	/** 로그인 토큰(access)을 찾는다. find와 같이 트랜잭션 없이 문장 하나로 읽는다. */
	public FoundLogin findLogin(String accessHash, long now) {
		List<FoundLogin> rows = this.jdbc.query("""
				SELECT a.id, a.project, a.user_id, pp.name, a.client_id, a.scope, a.last_used_at, p.`key` IS NOT NULL AS open
				FROM agent_logins a
				JOIN project_people pp ON pp.project = a.project AND pp.user_id = a.user_id AND pp.status = 'active'
				LEFT JOIN projects p ON p.`key` = a.project AND p.closed_at IS NULL
				WHERE a.access_hash = ? AND a.revoked_at IS NULL AND a.access_expires_at > ? AND a.ends_at > ?
				LIMIT 1
				""", (row, n) -> new FoundLogin(Optional.of(new LiveAgentLoginDto(row.getLong("id"), row.getString("project"),
				row.getLong("user_id"), row.getString("name"), row.getString("client_id"), row.getString("scope"),
				row.getObject("last_used_at", Long.class))), row.getBoolean("open")), accessHash, now, now);
		return rows.isEmpty() ? new FoundLogin(Optional.empty(), false) : rows.get(0);
	}

	/**
	 * 서버가 발급한 적 있는 토큰인지 본다. 폐기됐거나 다른 종류의 토큰이어도 true다. 이런 토큰은 맞히려고 지어낸 값이
	 * 아니라서 틀린 횟수로 세지 않는다.
	 */
	public boolean known(String token) {
		Boolean found = this.jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM members WHERE token_hash = ?)",
				Boolean.class, Tokens.hash(token));
		return Boolean.TRUE.equals(found);
	}

}
