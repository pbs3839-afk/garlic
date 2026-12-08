package garlic.member.repository;

import java.util.List;
import java.util.Optional;

import garlic.member.dto.InviteDto;
import garlic.member.entity.InviteEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class InviteRepository {

	private final InviteJpaRepository invites;

	InviteRepository(InviteJpaRepository invites) {
		this.invites = invites;
	}

	@Transactional
	public long insert(String project, String email, String role, String name, String tokenHash, Long byUser, long now,
			long expiresAt) {
		return this.invites.saveAndFlush(new InviteEntity(project, email, role, name, tokenHash, byUser, now, expiresAt))
			.id();
	}

	@Transactional(readOnly = true)
	public Optional<InviteDto> byHash(String tokenHash) {
		return this.invites.findRowsByHash(tokenHash).stream().findFirst().map(InviteRepository::invite);
	}

	@Transactional(readOnly = true)
	public Optional<InviteDto> byId(String project, long id) {
		return this.invites.findRowsById(project, id).stream().findFirst().map(InviteRepository::invite);
	}

	@Transactional
	public void expireOld(String project, long now) {
		this.invites.expireOld(project, now);
	}

	@Transactional(readOnly = true)
	public List<InviteDto> open(String project, long now) {
		return this.invites.findOpenRows(project, now).stream().map(InviteRepository::invite).toList();
	}

	@Transactional
	public int accept(long id, long userId, long now) {
		return this.invites.accept(id, userId, now);
	}

	@Transactional
	public int cancel(String project, long id, long userId, long now) {
		return this.invites.cancel(project, id, userId, now);
	}

	private static InviteDto invite(Object[] r) {
		Long byUser = (r[7] == null) ? null : ((Number) r[7]).longValue();
		return new InviteDto(((Number) r[0]).longValue(), (String) r[1], (String) r[2], (String) r[3], (String) r[4],
				(String) r[5], (String) r[6], byUser, (byUser == null) ? "server" : (String) r[8],
				((Number) r[9]).longValue(), ((Number) r[10]).longValue());
	}

}
