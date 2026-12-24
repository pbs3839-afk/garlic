package garlic.worklog.repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import garlic.common.SqlText;
import garlic.worklog.dto.LogItemDto;
import garlic.worklog.dto.LogPageDto;
import garlic.worklog.dto.NewLogDto;
import garlic.worklog.entity.WorkLogEntity;
import garlic.worklog.entity.WorkLogItemEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class WorkLogRepository {

	private static String like(String column, String param) {
		return "collate(" + column + " as utf8mb4_0900_ai_ci) like :" + param + " escape '!'";
	}

	private final WorkLogJpaRepository logs;

	private final EntityManager entities;

	WorkLogRepository(WorkLogJpaRepository logs, EntityManager entities) {
		this.logs = logs;
		this.entities = entities;
	}

	@Transactional
	public long insert(NewLogDto log) {
		long id = this.logs.saveAndFlush(new WorkLogEntity(log)).id();
		for (Long itemId : log.itemIds()) {
			this.entities.persist(new WorkLogItemEntity(id, itemId, log.project(), log.slipIds().contains(itemId)));
		}
		this.entities.flush();
		return id;
	}

	@Transactional(readOnly = true)
	public LogPageDto logs(String project, String role, String query, int offset, int limit) {
		StringBuilder where = new StringBuilder(" from WorkLogEntity w where w.project = :project");
		if (role != null) {
			where.append(" and (w.agentRole = :role or w.nextRole = :role)");
		}
		if (query != null) {
			where.append(" and (").append(like("w.summary", "q")).append(" or ").append(like("w.changed", "q"))
				.append(" or ").append(like("w.handoffNote", "q")).append(" or ").append(like("w.branch", "q"))
				.append(" or ").append(like("w.author", "q")).append(")");
		}
		TypedQuery<Long> count = this.entities.createQuery("select count(w)" + where, Long.class);
		TypedQuery<WorkLogEntity> page = this.entities
			.createQuery("select w" + where + " order by w.createdAt desc, w.id desc", WorkLogEntity.class);
		for (TypedQuery<?> q : List.of(count, page)) {
			q.setParameter("project", project);
			if (role != null) {
				q.setParameter("role", role);
			}
			if (query != null) {
				q.setParameter("q", "%" + SqlText.escapeLike(query) + "%");
			}
		}
		int total = count.getSingleResult().intValue();
		List<WorkLogEntity> rows = page.setFirstResult(offset).setMaxResults(limit).getResultList();

		Map<Long, List<LogItemDto>> linked = new HashMap<>();
		if (!rows.isEmpty()) {
			List<?> found = this.entities
				.createNativeQuery("SELECT l.log_id, i.id, i.title, i.status FROM work_log_items l JOIN items i ON i.id = l.item_id "
						+ "WHERE l.log_id IN (:ids) ORDER BY i.id")
				.setParameter("ids", rows.stream().map(WorkLogEntity::id).toList())
				.getResultList();
			for (Object one : found) {
				Object[] row = (Object[]) one;
				linked.computeIfAbsent(((Number) row[0]).longValue(), id -> new ArrayList<>())
					.add(new LogItemDto(((Number) row[1]).longValue(), (String) row[2], (String) row[3]));
			}
		}
		return new LogPageDto(total, rows.stream().map(row -> row.toRow(linked.getOrDefault(row.id(), List.of()))).toList());
	}

	@Transactional(readOnly = true)
	public long countCreatedSince(String project, long since) {
		return this.logs.countByProjectAndCreatedAtGreaterThanEqual(project, since);
	}

	/** 규칙마다 since 뒤에 지적받은 작업 기록의 수. */
	@Transactional(readOnly = true)
	public java.util.Map<Long, Integer> slipCounts(String project, List<Long> itemIds, long since) {
		java.util.Map<Long, Integer> counts = new java.util.LinkedHashMap<>();
		if (itemIds.isEmpty()) {
			return counts;
		}
		List<?> rows = this.entities
			.createNativeQuery("SELECT w.item_id, count(*) FROM work_log_items w JOIN work_logs l ON l.id = w.log_id "
					+ "WHERE w.project = :project AND w.slip = 1 AND w.item_id IN (:ids) AND l.created_at >= :since "
					+ "GROUP BY w.item_id ORDER BY w.item_id")
			.setParameter("project", project)
			.setParameter("ids", itemIds)
			.setParameter("since", since)
			.getResultList();
		for (Object one : rows) {
			Object[] row = (Object[]) one;
			counts.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
		}
		return counts;
	}

	/** since 뒤에 least번 넘게 지적받은, 지금 따르는 중인 지켜야 할 것. 많이 지적된 것부터. */
	@Transactional(readOnly = true)
	public List<garlic.worklog.dto.SlippedRuleDto> slippedRules(String project, long since, int least) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT i.id, i.title, i.guard_kind, i.guard_check, count(*) AS slips FROM work_log_items w "
					+ "JOIN work_logs l ON l.id = w.log_id JOIN items i ON i.id = w.item_id AND i.project = w.project "
					+ "WHERE w.project = :project AND w.slip = 1 AND l.created_at >= :since AND i.status = '" + garlic.item.entity.ItemStatus.VALID + "' "
					+ "AND i.approved_by IS NOT NULL GROUP BY i.id, i.title, i.guard_kind, i.guard_check "
					+ "HAVING count(*) >= :least ORDER BY slips DESC, i.id")
			.setParameter("project", project)
			.setParameter("since", since)
			.setParameter("least", least)
			.getResultList();
		return rows.stream().map(one -> {
			Object[] r = (Object[]) one;
			garlic.item.dto.GuardDto guard = (r[2] == null) ? null : new garlic.item.dto.GuardDto((String) r[2], (String) r[3]);
			return new garlic.worklog.dto.SlippedRuleDto(((Number) r[0]).longValue(), (String) r[1], guard,
					((Number) r[4]).intValue());
		}).toList();
	}

	/**
	 * 승인된 뒤 since 전부터 따르는 중인데, since 뒤의 작업 기록이 근거나 지적으로 한 번도 적지 않은 글 규칙.
	 * 검사(guard)가 지키는 규칙은 brief에 번호만 실려 토큰을 거의 쓰지 않으니 넣지 않는다. AI 세팅(is_setting)도 넣지 않는다. 오래된 것부터.
	 */
	@Transactional(readOnly = true)
	public List<garlic.item.dto.UnusedRuleDto> unusedRules(String project, long since) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT i.id, i.title, i.approved_at, (SELECT max(l.created_at) FROM work_log_items w "
					+ "JOIN work_logs l ON l.id = w.log_id WHERE w.project = i.project AND w.item_id = i.id) AS last_used "
					+ "FROM items i JOIN kinds k ON k.project = i.project AND k.`key` = i.kind "
					+ "WHERE i.project = :project AND k.is_setting = 0 AND i.status = '" + garlic.item.entity.ItemStatus.VALID + "' "
					+ "AND i.approved_by IS NOT NULL AND i.guard_kind IS NULL AND i.approved_at < :since AND i.updated_at < :since "
					+ "AND NOT EXISTS (SELECT 1 FROM work_log_items w JOIN work_logs l ON l.id = w.log_id "
					+ "WHERE w.project = i.project AND w.item_id = i.id AND l.created_at >= :since) "
					+ "ORDER BY i.approved_at, i.id")
			.setParameter("project", project)
			.setParameter("since", since)
			.getResultList();
		return rows.stream().map(one -> {
			Object[] r = (Object[]) one;
			Long last = (r[3] == null) ? null : ((Number) r[3]).longValue();
			return new garlic.item.dto.UnusedRuleDto(((Number) r[0]).longValue(), (String) r[1], ((Number) r[2]).longValue(), last);
		}).toList();
	}

}
