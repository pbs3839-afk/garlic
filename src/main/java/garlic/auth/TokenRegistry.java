package garlic.auth;

import java.util.Optional;

import garlic.member.dto.TokenHolderDto;
import garlic.member.repository.MemberRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TokenRegistry {

	private static final Logger log = LoggerFactory.getLogger(TokenRegistry.class);

	public record Found(Optional<TokenHolderDto> member, boolean elsewhere) {
	}

	private final MemberRepository members;

	public TokenRegistry(MemberRepository members, @Value("${GARLIC_TOKENS:}") String oldMemberTokens,
			@Value("${GARLIC_ADMIN_TOKENS:}") String oldAdminTokens) {
		this.members = members;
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

}
