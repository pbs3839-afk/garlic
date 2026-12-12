package garlic.project.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

import garlic.project.dto.DayDto;
import garlic.project.dto.KeyLabelDto;
import garlic.project.dto.KindDto;
import garlic.project.dto.KindRuleDto;
import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectHistoryDto;
import garlic.project.dto.ProjectPathsDto;
import garlic.project.dto.RoleDto;
import garlic.project.entity.KindEntity;
import garlic.project.entity.ProjectEntity;
import garlic.project.entity.ProjectHistoryEntity;
import garlic.project.entity.RoleEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ProjectRepository {

	private final ProjectJpaRepository projects;

	private final RoleJpaRepository roles;

	private final KindJpaRepository kinds;

	private final ProjectHistoryJpaRepository history;

	private final EntityManager entities;

	ProjectRepository(ProjectJpaRepository projects, RoleJpaRepository roles, KindJpaRepository kinds,
			ProjectHistoryJpaRepository history, EntityManager entities) {
		this.projects = projects;
		this.roles = roles;
		this.kinds = kinds;
		this.history = history;
		this.entities = entities;
	}

	private void write(String sql, Object... params) {
		Query query = this.entities.createNativeQuery(sql);
		for (int i = 0; i < params.length; i++) {
			query.setParameter(i + 1, params[i]);
		}
		query.executeUpdate();
	}

	@Transactional(readOnly = true)
	public Optional<ProjectDto> project(String key) {
		return this.projects.findById(key).map(ProjectEntity::toProject);
	}

	@Transactional(readOnly = true)
	public boolean exists(String key) {
		return this.projects.existsById(key);
	}

	@Transactional(readOnly = true)
	public boolean open(String key) {
		return this.projects.existsByCodeAndClosedAtIsNull(key);
	}

	@Transactional
	public boolean close(String project, String by, long now) {
		if (this.projects.close(project, by, now) == 0) {
			return false;
		}
		ProjectDto closed = this.projects.findById(project).orElseThrow().toProject();
		write(ProjectSql.CLOSED_HISTORY, project, project, by, closed.label(), 1, closed.closedAt());
		return true;
	}

	@Transactional
	public boolean reopen(String project, long closedAt, String by, long now) {
		if (this.projects.reopen(project, closedAt) == 0) {
			return false;
		}
		String label = this.projects.findById(project).orElseThrow().label();
		write(ProjectSql.CLOSED_HISTORY, project, project, by, label, 0, Math.max(now, closedAt));
		return true;
	}

	@Transactional(readOnly = true)
	public List<RoleDto> roles(String project) {
		return this.roles.findByProjectOrderByCode(project).stream().map(RoleEntity::toRole).toList();
	}

	@Transactional(readOnly = true)
	public List<KindDto> kinds(String project) {
		return this.kinds.findByProjectOrderByCode(project).stream().map(KindEntity::toKind).toList();
	}

	@Transactional
	public void setSpace(String project, long spaceId) {
		this.projects.setSpace(project, spaceId);
	}

	@Transactional(readOnly = true)
	public int agentsSince(String project, long since) {
		return (int) this.projects.countAgentsSince(project, since);
	}

	@Transactional(readOnly = true)
	public int connectedAgents(String project, long now) {
		return (int) this.projects.countConnectedAgents(project, now);
	}

	@Transactional(readOnly = true)
	public List<DayDto> logsPerDay(String project, long from) {
		return this.projects.logsPerDay(project, from).stream()
			.map(r -> new DayDto(((Number) r[0]).longValue(), ((Number) r[1]).intValue()))
			.toList();
	}

	@Transactional(readOnly = true)
	public Optional<KindRuleDto> kind(String project, String key) {
		return this.kinds.findByProjectAndCodeAndActiveTrue(project, key).map(KindEntity::toKindRule);
	}

	@Transactional(readOnly = true)
	public Optional<KindRuleDto> kindEvenIfOff(String project, String key) {
		return this.kinds.findByProjectAndCode(project, key).map(KindEntity::toKindRule);
	}

	@Transactional(readOnly = true)
	public Optional<String> projectLabel(String project) {
		return this.projects.findById(project).map(ProjectEntity::label);
	}

	@Transactional(readOnly = true)
	public List<KeyLabelDto> roleLabels(String project) {
		return this.roles.findByProjectAndActiveTrueOrderByCode(project).stream()
			.map(role -> new KeyLabelDto(role.code(), role.label()))
			.toList();
	}

	@Transactional(readOnly = true)
	public List<KeyLabelDto> kindLabels(String project) {
		return this.kinds.findByProjectOrderByCode(project).stream()
			.map(kind -> new KeyLabelDto(kind.code(), kind.label()))
			.toList();
	}

	@Transactional(readOnly = true)
	public List<String> kindKeys(String project) {
		return this.kinds.findByProjectAndActiveTrueOrderByCode(project).stream().map(KindEntity::code).toList();
	}

	@Transactional(readOnly = true)
	public List<String> roleKeysForAll(String project) {
		return this.roles.findByProjectAndForAllTrueOrderByCode(project).stream().map(RoleEntity::code).toList();
	}

	@Transactional(readOnly = true)
	public List<String> settingKindKeys(String project) {
		return this.kinds.findByProjectAndSettingTrueAndActiveTrueOrderByCode(project).stream()
			.map(KindEntity::code)
			.toList();
	}

	@Transactional(readOnly = true)
	public List<String> roleKeys(String project) {
		return this.roles.findByProjectAndActiveTrueOrderByCode(project).stream().map(RoleEntity::code).toList();
	}

	@Transactional(readOnly = true)
	public long updatedAt(String project) {
		ProjectEntity found = this.projects.findById(project).orElseThrow();
		return Math.max(Math.max(found.createdAt(), found.updatedAt()), this.projects.lastHistoryAt(project));
	}

	@Transactional
	public void rename(String project, String label, String by, long now) {
		String before = this.projects.lock(project).map(ProjectEntity::label).orElse(null);
		if (before == null || before.equals(label)) {
			return;
		}
		this.projects.rename(project, label, by, now);
		long at = this.projects.findById(project).orElseThrow().updatedAt();
		write(ProjectSql.LABEL_HISTORY, project, project, by, label, before, at);
	}

	@Transactional(readOnly = true)
	public ProjectPathsDto paths(String project) {
		return this.projects.findById(project).map(ProjectEntity::toPaths).orElse(ProjectPathsDto.EMPTY);
	}

	@Transactional
	public void setPaths(String project, ProjectPathsDto paths, String by, long now) {
		this.projects.setPaths(project, paths.reposText(), paths.partPathsText(), by, now);
		long at = this.projects.findById(project).orElseThrow().updatedAt();
		write(ProjectSql.PATHS_HISTORY, project, by, paths.reposText(), paths.partPathsText(), at);
	}

	/** GitHub 웹훅 비밀값. 없거나 끈 프로젝트는 빈 값이다. */
	@Transactional(readOnly = true)
	public Optional<String> webhookSecret(String project) {
		return this.projects.findById(project).map(ProjectEntity::githubWebhookSecret);
	}

	/** 비밀값을 바꾼다. null이면 웹훅을 끈다. 이력에는 켬/끔만 남기고 값은 남기지 않는다. */
	@Transactional
	public void setWebhookSecret(String project, String secret, String by, long now) {
		this.projects.setWebhookSecret(project, secret, by, now);
		long at = this.projects.findById(project).orElseThrow().updatedAt();
		write(ProjectSql.WEBHOOK_HISTORY, project, by, secret != null, at);
	}

	@Transactional
	public void create(String key, String label, String by, long now, String from) {
		write(ProjectSql.INSERT_PROJECT, key, label, now);
		write(ProjectSql.COPY_ROLES, key, by, now, from);
		write(ProjectSql.COPY_KINDS, key, by, now, from);
		write(ProjectSql.ROLES_HISTORY, key);
		write(ProjectSql.KINDS_HISTORY, key);
	}

	@Transactional
	public void addRole(String project, RoleDto role, String by, long now) {
		this.roles.saveAndFlush(new RoleEntity(project, role, by, now));
		write(ProjectSql.ROLE_HISTORY, project, role.key());
	}

	@Transactional
	public void changeRole(String project, RoleDto role, String by, long now) {
		if (this.roles.change(project, role.key(), role.label(), role.active(), role.forAll(), role.suggestSkills(), by, now) > 0) {
			write(ProjectSql.ROLE_HISTORY, project, role.key());
		}
	}

	@Transactional
	public void addKind(String project, KindDto kind, String by, long now) {
		this.kinds.saveAndFlush(new KindEntity(project, kind, by, now));
		write(ProjectSql.KIND_HISTORY, project, kind.key());
	}

	@Transactional
	public void changeKind(String project, KindDto kind, String by, long now) {
		if (this.kinds.change(project, kind.key(), kind.label(), kind.needsApproval(), kind.needsReason(), kind.active(),
				by, now) > 0) {
			write(ProjectSql.KIND_HISTORY, project, kind.key());
		}
	}

	@Transactional(readOnly = true)
	public List<ProjectHistoryDto> history(String project) {
		return this.history.findByProjectOrderById(project).stream().map(ProjectHistoryEntity::toChange).toList();
	}

}
