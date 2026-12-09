package garlic.auth;

import java.util.Optional;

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

	public record Found(Optional<TokenHolderDto> member, boolean elsewhere) {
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

	public Found find(String project, String token) {
		String hash = Tokens.hash(token);
		Optional<TokenHolderDto> member = this.members.findLiveAgent(project, hash);
		if (member.isPresent()) {
			return new Found(member, false);
		}
		return new Found(Optional.empty(), this.members.liveAgentSomewhere(hash));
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
