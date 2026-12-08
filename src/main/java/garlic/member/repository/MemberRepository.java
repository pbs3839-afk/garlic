package garlic.member.repository;

import java.util.List;
import java.util.Optional;

import garlic.member.dto.AgentTokenDto;
import garlic.member.dto.TokenHolderDto;
import garlic.member.entity.MemberEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class MemberRepository {

	private final MemberJpaRepository members;

	MemberRepository(MemberJpaRepository members) {
		this.members = members;
	}

	@Transactional(readOnly = true)
	public Optional<TokenHolderDto> findLiveAgent(String project, String tokenHash) {
		return this.members.findLiveAgent(project, tokenHash).map(MemberEntity::toHolder);
	}

	@Transactional(readOnly = true)
	public boolean liveAgentSomewhere(String tokenHash) {
		return this.members.existsLiveAgent(tokenHash);
	}

	@Transactional
	public int revoke(String project, long id, String by, long now) {
		return this.members.revoke(project, id, by, now);
	}

	@Transactional
	public long insertAgent(String project, String name, long userId, String label, String tokenHash, long now) {
		return this.members.saveAndFlush(new MemberEntity(project, name, "member", tokenHash, name, now, userId, label))
			.id();
	}

	@Transactional(readOnly = true)
	public int liveAgentCount(String project, long userId) {
		return (int) this.members.countLiveAgents(project, userId);
	}

	@Transactional(readOnly = true)
	public Optional<AgentTokenDto> agentToken(String project, long id) {
		return this.members.findAgentToken(project, id).map(MemberEntity::toAgentToken);
	}

	@Transactional(readOnly = true)
	public List<AgentTokenDto> liveAgentTokens(String project) {
		return this.members.findLiveAgentTokens(project).stream().map(MemberEntity::toAgentToken).toList();
	}

	@Transactional(readOnly = true)
	public int usedTokensSince(String project, long since) {
		return (int) this.members.countUsedSince(project, since);
	}

	@Transactional
	public void touch(long id, long now) {
		this.members.touch(id, now, now - 60_000L);
	}

}
