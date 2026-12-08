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
			this.entities.persist(new WorkLogItemEntity(id, itemId, log.project()));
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

}
