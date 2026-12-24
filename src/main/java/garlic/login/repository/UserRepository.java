package garlic.login.repository;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import jakarta.persistence.EntityManager;

import garlic.login.dto.SpaceDto;
import garlic.login.dto.UserDto;
import garlic.login.entity.SpaceEntity;
import garlic.login.entity.UserEntity;
import garlic.login.entity.UserGoogleAccountEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class UserRepository {

	private final UserJpaRepository users;

	private final SpaceJpaRepository spaces;

	private final EntityManager entities;

	UserRepository(UserJpaRepository users, SpaceJpaRepository spaces, EntityManager entities) {
		this.users = users;
		this.spaces = spaces;
		this.entities = entities;
	}

	@Transactional(readOnly = true)
	public Optional<UserDto> bySub(String sub) {
		return this.users.findByGoogleSub(sub).map(UserEntity::toUser);
	}

	@Transactional(readOnly = true)
	public Optional<UserDto> byEmail(String email) {
		return this.users.findByEmail(email).map(UserEntity::toUser);
	}

	@Transactional(readOnly = true)
	public Optional<UserDto> byId(long id) {
		return this.users.findById(id).map(UserEntity::toUser);
	}

	@Transactional
	public void lock(long id) {
		if (this.users.lock(id).isEmpty()) {
			throw new NoSuchElementException("No value present");
		}
	}

	@Transactional
	public boolean lockLive(long id) {
		return this.users.lock(id).map(UserEntity::toUser).filter(user -> user.email() != null).isPresent();
	}

	@Transactional
	public long insert(String sub, String email, String name, long now) {
		long id = this.users.saveAndFlush(new UserEntity(email, name, now)).id();
		this.entities.persist(new UserGoogleAccountEntity(id, sub, now));
		this.entities.flush();
		return id;
	}

	@Transactional
	public void refresh(long id, String email, String name, long now) {
		this.users.refresh(id, email, name, now);
	}

	@Transactional
	public boolean erase(long id, long now) {
		return this.users.erase(id, now) == 1 && this.users.unlinkGoogle(id) == 1;
	}

	@Transactional(readOnly = true)
	public Optional<SpaceDto> personalSpace(long userId) {
		return this.spaces.findByKindAndOwnerUserId("personal", userId).map(SpaceEntity::toSpace);
	}

	@Transactional
	public long insertPersonalSpace(long userId, String name, long now) {
		return this.spaces.saveAndFlush(SpaceEntity.personal(userId, name, now)).id();
	}

	@Transactional(readOnly = true)
	public List<SpaceDto> spaces(long userId) {
		return personalSpace(userId).map(List::of).orElse(List.of());
	}

	@Transactional(readOnly = true)
	public long countCreatedSince(long since) {
		return this.users.countByCreatedAtGreaterThanEqual(since);
	}

}
