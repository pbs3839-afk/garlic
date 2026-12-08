package garlic.login.repository;

import java.util.List;

import garlic.login.entity.LoginSessionEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface LoginSessionJpaRepository extends JpaRepository<LoginSessionEntity, Long> {

	@Query("select s, u from LoginSessionEntity s, UserEntity u where u.id = s.userId and s.tokenHash = :hash "
			+ "and u.email is not null")
	List<Object[]> findWithUser(@Param("hash") String tokenHash);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update LoginSessionEntity s set s.endedAt = greatest(:now, s.createdAt) "
			+ "where s.tokenHash = :hash and s.endedAt is null")
	int end(@Param("hash") String tokenHash, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update LoginSessionEntity s set s.endedAt = greatest(:now, s.createdAt) "
			+ "where s.userId = :userId and s.endedAt is null")
	int endAllOf(@Param("userId") long userId, @Param("now") long now);

}
