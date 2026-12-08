package garlic.login.repository;

import java.util.Optional;

import garlic.login.dto.LoginSessionDto;
import garlic.login.dto.UserDto;
import garlic.login.entity.LoginSessionEntity;
import garlic.login.entity.UserEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class LoginSessionRepository {

	private final LoginSessionJpaRepository sessions;

	LoginSessionRepository(LoginSessionJpaRepository sessions) {
		this.sessions = sessions;
	}

	@Transactional
	public void insert(long userId, String tokenHash, long now, long expiresAt) {
		this.sessions.saveAndFlush(new LoginSessionEntity(userId, tokenHash, now, expiresAt));
	}

	@Transactional(readOnly = true)
	public Optional<LoginSessionDto> find(String tokenHash, long now) {
		return this.sessions.findWithUser(tokenHash).stream().findFirst().map(row -> {
			LoginSessionEntity session = (LoginSessionEntity) row[0];
			UserDto user = ((UserEntity) row[1]).toUser();
			return new LoginSessionDto(session.id(), session.userId(), user.email(), user.name(), session.live(now));
		});
	}

	@Transactional
	public void end(String tokenHash, long now) {
		this.sessions.end(tokenHash, now);
	}

	@Transactional
	public void endAllOf(long userId, long now) {
		this.sessions.endAllOf(userId, now);
	}

}
