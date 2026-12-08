package garlic.login.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import garlic.login.entity.UserEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface UserJpaRepository extends JpaRepository<UserEntity, Long> {

	@Query("select u from UserEntity u, UserGoogleAccountEntity g where g.userId = u.id and g.googleSub = :sub")
	Optional<UserEntity> findByGoogleSub(@Param("sub") String sub);

	Optional<UserEntity> findByEmail(String email);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from UserEntity u where u.id = :id")
	Optional<UserEntity> lock(@Param("id") long id);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update UserEntity u set u.email = :email, u.name = :name, u.updatedAt = greatest(:now, u.createdAt) "
			+ "where u.id = :id and (u.email <> :email or u.name <> :name)")
	int refresh(@Param("id") long id, @Param("email") String email, @Param("name") String name, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update UserEntity u set u.email = null, u.name = '', u.updatedAt = greatest(:now, u.createdAt) "
			+ "where u.id = :id and u.email is not null")
	int erase(@Param("id") long id, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from UserGoogleAccountEntity g where g.userId = :id")
	int unlinkGoogle(@Param("id") long id);

	long countByCreatedAtGreaterThanEqual(long since);

}
