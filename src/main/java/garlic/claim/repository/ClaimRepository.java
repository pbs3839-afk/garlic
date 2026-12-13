package garlic.claim.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

import garlic.claim.dto.ClaimDto;
import garlic.claim.dto.ClaimFinishedDto;
import garlic.claim.entity.ClaimAreaEntity;
import garlic.claim.entity.ClaimEntity;
import garlic.claim.service.ClaimRules;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ClaimRepository {

	private static final String COVERS = "(LOWER(a.path) = LOWER(?) "
			+ "OR SUBSTR(LOWER(?), 1, CHAR_LENGTH(a.path) + 1) = CONCAT(LOWER(a.path), '/'))";

	private static final String OVERLAPS = "(LOWER(a.path) = LOWER(?) "
			+ "OR SUBSTR(LOWER(a.path), 1, CHAR_LENGTH(?) + 1) = CONCAT(LOWER(?), '/') "
			+ "OR SUBSTR(LOWER(?), 1, CHAR_LENGTH(a.path) + 1) = CONCAT(LOWER(a.path), '/'))";

	private static final String COLUMNS = "c.id, c.author, c.agent_role, c.tool, c.branch, c.summary, c.created_at, c.expires_at";

	private final ClaimJpaRepository claims;

	private final EntityManager entities;

	ClaimRepository(ClaimJpaRepository claims, EntityManager entities) {
		this.claims = claims;
		this.entities = entities;
	}

	private Query native_(String sql, Object... params) {
		Query query = this.entities.createNativeQuery(sql);
		for (int i = 0; i < params.length; i++) {
			query.setParameter(i + 1, params[i]);
		}
		return query;
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> rows(String sql, Object... params) {
		return native_(sql, params).getResultList();
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

	private ClaimDto claim(Object[] r) {
		long id = number(r[0]);
		return new ClaimDto(id, (String) r[1], (String) r[2], (String) r[3], (String) r[4], (String) r[5], areas(id),
				number(r[6]), number(r[7]));
	}

	@Transactional(readOnly = true)
	public List<ClaimDto> live(String project, long now) {
		return rows("SELECT " + COLUMNS + " FROM work_claims c "
				+ "WHERE c.project = ? AND c.status = 'active' AND c.expires_at > ? ORDER BY c.created_at, c.id", project, now)
			.stream()
			.map(this::claim)
			.toList();
	}

	@Transactional(readOnly = true)
	public Optional<ClaimDto> liveMine(String project, String owner, String branch, long now) {
		return rows("SELECT " + COLUMNS + " FROM work_claims c WHERE c.project = ? AND c.author = ? AND c.branch = ? "
				+ "AND c.status = 'active' AND c.expires_at > ?", project, owner, branch, now)
			.stream()
			.findFirst()
			.map(this::claim);
	}

	@Transactional(readOnly = true)
	public List<String> liveBranches(String project, String owner, long now) {
		return this.claims.findLiveBranches(project, owner, now);
	}

	@Transactional(readOnly = true)
	public Optional<ClaimDto> overlapping(String project, long exceptClaim, String path, long now) {
		return rows("SELECT " + COLUMNS + " FROM work_claims c WHERE c.project = ? AND c.id <> ? AND c.status = 'active' "
				+ "AND c.expires_at > ? AND EXISTS (SELECT 1 FROM work_claim_areas a WHERE a.claim_id = c.id AND " + OVERLAPS
				+ ") ORDER BY c.created_at, c.id LIMIT 1", project, exceptClaim, now, path, path, path, path)
			.stream()
			.findFirst()
			.map(this::claim);
	}

	@Transactional(readOnly = true)
	public Optional<ClaimDto> covering(String project, String path, long now) {
		return rows("SELECT " + COLUMNS + " FROM work_claims c WHERE c.project = ? AND c.status = 'active' "
				+ "AND c.expires_at > ? AND EXISTS (SELECT 1 FROM work_claim_areas a WHERE a.claim_id = c.id AND " + COVERS
				+ ") ORDER BY c.created_at, c.id LIMIT 1", project, now, path, path)
			.stream()
			.findFirst()
			.map(this::claim);
	}

	@Transactional(readOnly = true)
	public Optional<Long> expiredMine(String project, String owner, String branch, String path, long now) {
		return rows("SELECT c.id, c.status, c.expires_at, c.release_reason FROM work_claims c WHERE c.project = ? "
				+ "AND c.author = ? AND c.branch = ? AND EXISTS (SELECT 1 FROM work_claim_areas a "
				+ "WHERE a.claim_id = c.id AND " + COVERS + ") ORDER BY c.id DESC LIMIT 1", project, owner, branch, path, path)
			.stream()
			.findFirst()
			.filter(r -> ("active".equals(r[1]) && number(r[2]) <= now) || "expired".equals(r[3]))
			.map(r -> number(r[0]));
	}

	@Transactional(readOnly = true)
	public List<ClaimFinishedDto> recentlyFinished(String project, String owner, String branch, List<String> paths, long since,
			int limit) {
		StringBuilder any = new StringBuilder();
		List<Object> params = new ArrayList<>(List.of(project, since, owner, branch));
		for (String path : paths) {
			any.append(any.isEmpty() ? "" : " OR ").append(OVERLAPS);
			params.addAll(List.of(path, path, path, path));
		}
		params.add(limit);
		return rows("SELECT c.id, c.author, c.branch, c.release_reason, c.released_at, MIN(a.path) AS area "
				+ "FROM work_claims c JOIN work_claim_areas a ON a.claim_id = c.id "
				+ "WHERE c.project = ? AND c.status = 'released' AND c.released_at >= ? "
				+ "AND NOT (c.author = ? AND c.branch = ?) AND (" + any + ") "
				+ "GROUP BY c.id, c.author, c.branch, c.release_reason, c.released_at "
				+ "ORDER BY c.released_at DESC, c.id DESC LIMIT ?", params.toArray())
			.stream()
			.map(r -> new ClaimFinishedDto(number(r[0]), (String) r[1], (String) r[2], (String) r[3], number(r[4]), (String) r[5]))
			.toList();
	}

	@Transactional(readOnly = true)
	public boolean exists(String project, long id) {
		return this.claims.existsByIdAndProject(id, project);
	}

	/**
	 * 표시를 바꾸기 전에 프로젝트 줄을 잠근다. 등록과 풀기가 모두 이 잠금을 먼저 잡아서, 등록이 읽은 내 표시를 그 사이에
	 * 남이 풀지 못한다. 묶음이 끝날 때까지 잡고 있다.
	 */
	@Transactional
	public void lockProject(String project) {
		native_(ClaimSql.LOCK_PROJECT, project).getResultList();
	}

	@Transactional
	public void prepare(String project, long now) {
		lockProject(project);
		native_(ClaimSql.SWEEP_EXPIRED, now, project, now).executeUpdate();
	}

	@Transactional
	public long insert(String project, String owner, String role, String branch, String summary, long now,
			long expiresAt) {
		return insert(project, owner, role, null, branch, summary, null, now, expiresAt);
	}

	@Transactional
	public long insert(String project, String owner, String role, String tool, String branch, String summary,
			Long taskId, long now, long expiresAt) {
		return this.claims.saveAndFlush(new ClaimEntity(project, owner, role, tool, branch, summary, taskId, now, expiresAt))
			.id();
	}

	@Transactional(readOnly = true)
	public Optional<Long> taskOf(long claimId) {
		return this.claims.findTaskId(claimId);
	}

	@Transactional
	public int linkTask(long claimId, long taskId) {
		return this.claims.linkTask(claimId, taskId);
	}

	@Transactional
	public void addArea(long claimId, String path) {
		this.entities.persist(new ClaimAreaEntity(claimId, path));
		this.entities.flush();
	}

	@Transactional
	public int extend(long id, long expiresAt, long now) {
		return this.claims.extend(id, expiresAt, now, ClaimRules.LIFE_HOURS * ClaimRules.HOUR);
	}

	/** 표시를 푼다. claim_area와 같은 프로젝트 잠금을 잡고 푼다. */
	@Transactional
	public int release(String project, long id, String by, String reason, Long logId, long now) {
		lockProject(project);
		return this.claims.release(project, id, by, reason, logId, now);
	}

	/** 그 브랜치의 살아 있는 표시를 누구 것이든 모두 푼다. claim_area와 같은 프로젝트 잠금을 잡고 푼다. */
	@Transactional
	public int releaseBranch(String project, String branch, String by, long now) {
		lockProject(project);
		return this.claims.releaseBranch(project, branch, by, now);
	}

	/** 사람이 화면에서 표시를 푼다. claim_area와 같은 프로젝트 잠금을 잡고 푼다. */
	@Transactional
	public int forceRelease(String project, long id, String by, long now) {
		lockProject(project);
		return this.claims.forceRelease(project, id, by, now);
	}

	@Transactional(readOnly = true)
	public List<String> areas(long claimId) {
		return this.claims.findAreas(claimId);
	}

	@Transactional(readOnly = true)
	public long countCreatedSince(String project, long since) {
		return this.claims.countByProjectAndCreatedAtGreaterThanEqual(project, since);
	}

}
