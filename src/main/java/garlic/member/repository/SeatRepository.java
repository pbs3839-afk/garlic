package garlic.member.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.EntityManager;

import garlic.common.ApiError;
import garlic.login.dto.SignedIn;
import garlic.member.dto.MyProjectDto;
import garlic.member.dto.PersonDto;
import garlic.member.dto.SeatDto;
import garlic.member.entity.SeatEntity;
import garlic.member.entity.SeatRole;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class SeatRepository {

	private final SeatJpaRepository seats;

	private final MemberJpaRepository members;

	private final EntityManager entities;

	SeatRepository(SeatJpaRepository seats, MemberJpaRepository members, EntityManager entities) {
		this.seats = seats;
		this.members = members;
		this.entities = entities;
	}

	public static ApiError notFound() {
		return ApiError.notFound("없는 프로젝트이거나 들어갈 수 없는 프로젝트예요. 주소의 키를 확인하거나 주인에게 초대를 받아 주세요.");
	}

	static boolean lockProjectRow(EntityManager entities, String project) {
		return !entities.createNativeQuery("SELECT `key` FROM projects WHERE `key` = :project FOR UPDATE")
			.setParameter("project", project)
			.getResultList()
			.isEmpty();
	}

	@Transactional
	public boolean lockProject(String project) {
		return lockProjectRow(this.entities, project);
	}

	@Transactional(readOnly = true)
	public Optional<SeatDto> seat(String project, long userId) {
		return this.seats.findInOpenProject(project, userId).map(SeatEntity::toSeat);
	}

	@Transactional(readOnly = true)
	public Optional<SeatDto> seatEvenIfClosed(String project, long userId) {
		return this.seats.findByProjectAndUserId(project, userId).map(SeatEntity::toSeat);
	}

	@Transactional(readOnly = true)
	public List<SeatDto> activeSeatsOf(long userId) {
		return this.seats.findByUserIdAndStatusOrderByProject(userId, "active").stream().map(SeatEntity::toSeat).toList();
	}

	public SeatDto requireSeat(String project, SignedIn me) {
		return seat(project, me.userId()).filter(SeatDto::active).orElseThrow(SeatRepository::notFound);
	}

	@Transactional(readOnly = true)
	public Optional<SeatDto> seatById(String project, long id) {
		return this.seats.findByProjectAndId(project, id).map(SeatEntity::toSeat);
	}

	@Transactional(readOnly = true)
	public Optional<SeatDto> seatByName(String project, String name) {
		return this.seats.findByProjectAndName(project, name).map(SeatEntity::toSeat);
	}

	@Transactional(readOnly = true)
	public Optional<SeatDto> owner(String project) {
		return this.seats.findByProjectAndRoleAndStatus(project, SeatRole.OWNER, "active").map(SeatEntity::toSeat);
	}

	@Transactional(readOnly = true)
	public boolean nameTaken(String project, String name) {
		return this.seats.existsByProjectAndName(project, name) || this.members.existsByProjectAndName(project, name);
	}

	@Transactional
	public long insert(String project, long userId, String name, String role, String by, long now) {
		return this.seats.saveAndFlush(new SeatEntity(project, userId, name, role, by, now)).id();
	}

	@Transactional
	public int setRole(String project, long id, String role, String by, long now) {
		return this.seats.setRole(project, id, role, by, now);
	}

	@Transactional
	public int leave(String project, long id, String by, long now) {
		Optional<SeatDto> seat = seatById(project, id).filter(SeatDto::active);
		if (seat.isEmpty()) {
			return 0;
		}
		int changed = this.seats.leave(project, id, by, now);
		if (changed > 0) {
			this.entities
				.createNativeQuery("UPDATE agent_logins SET revoked_at = GREATEST(:now, created_at), revoked_by = 'server', "
						+ "revoke_reason = 'seat_removed' WHERE project = :project AND user_id = :userId AND revoked_at IS NULL")
				.setParameter("now", now)
				.setParameter("project", project)
				.setParameter("userId", seat.get().userId())
				.executeUpdate();
			this.members.revokeAllOf(project, seat.get().userId(), by, now);
		}
		return changed;
	}

	@Transactional(readOnly = true)
	public List<PersonDto> active(String project) {
		return this.seats.findActiveRows(project).stream()
			.map(r -> new PersonDto(((Number) r[0]).longValue(), ((Number) r[1]).longValue(), (String) r[2], (String) r[3],
					(String) r[4], ((Number) r[5]).longValue()))
			.toList();
	}

	@Transactional(readOnly = true)
	public List<MyProjectDto> projectsOf(long userId) {
		return this.seats.findProjectRows(userId).stream()
			.map(r -> new MyProjectDto((String) r[0], (String) r[1], (r[2] == null) ? null : ((Number) r[2]).longValue(),
					(String) r[3], ((Number) r[4]).intValue() == 1))
			.toList();
	}

	@Transactional(readOnly = true)
	public int ownedCount(long userId) {
		return (int) this.seats.countOwnedOpen(userId);
	}

	@Transactional(readOnly = true)
	public long ownedSince(long userId, long since) {
		return this.seats.countByUserIdAndRoleAndCreatedAtGreaterThanEqual(userId, SeatRole.OWNER, since);
	}

	@Transactional
	public int linkTokens(String project, String name, long userId) {
		return this.members.linkTokens(project, name, userId);
	}

}
