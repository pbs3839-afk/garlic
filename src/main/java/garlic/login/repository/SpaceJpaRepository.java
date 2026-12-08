package garlic.login.repository;

import java.util.Optional;

import garlic.login.entity.SpaceEntity;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpaceJpaRepository extends JpaRepository<SpaceEntity, Long> {

	Optional<SpaceEntity> findByKindAndOwnerUserId(String kind, long ownerUserId);

}
