package garlic.brief.repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

import garlic.brief.dto.BriefGuardDto;
import garlic.brief.dto.BriefHandoffDto;
import garlic.brief.dto.BriefLogDto;
import garlic.brief.dto.BriefWaitingDto;
import garlic.item.dto.ItemLineDto;
import garlic.item.entity.ItemStatus;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class BriefRepository {

	/**
	 * 지켜야 할 것은 사람이 승인한 유효 항목이다. 종류의 "사람 승인 필요"를 나중에 꺼도 이미 승인한 항목은 그대로 지켜야 할
	 * 것으로 남는다. 그래서 종류의 지금 설정이 아니라 항목에 남은 승인으로 가른다.
	 */
	private static final String BINDING = "i.status = '" + ItemStatus.VALID + "' AND i.approved_by IS NOT NULL";

	private static final String REFERENCE = "i.status = '" + ItemStatus.VALID + "' AND i.approved_by IS NULL";

	private static final String PENDING = "i.status = '" + ItemStatus.REVIEW + "'";

	private final EntityManager entities;

	BriefRepository(EntityManager entities) {
		this.entities = entities;
	}

	private Query query(String sql, Object... params) {
		Query query = this.entities.createNativeQuery(sql);
		for (int i = 0; i < params.length; i++) {
			query.setParameter(i + 1, params[i]);
		}
		return query;
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> rows(String sql, Object... params) {
		return query(sql, params).getResultList();
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

	@Transactional(readOnly = true)
	public List<BriefHandoffDto> handoffs(String project, String role, long since, int limit) {
		List<Object[]> rows = rows("SELECT id, author, agent_role, summary, handoff_note, branch, pr, created_at FROM work_logs "
				+ "WHERE project = ? AND next_role = ? AND created_at >= ? ORDER BY created_at DESC, id DESC LIMIT ?", project, role,
				since, limit);
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<Long, List<Long>> itemIds = new HashMap<>();
		List<?> links = this.entities
			.createNativeQuery("SELECT log_id, item_id FROM work_log_items WHERE log_id IN (:ids) ORDER BY item_id")
			.setParameter("ids", rows.stream().map(r -> number(r[0])).toList())
			.getResultList();
		for (Object one : links) {
			Object[] link = (Object[]) one;
			itemIds.computeIfAbsent(number(link[0]), id -> new ArrayList<>()).add(number(link[1]));
		}
		return rows.stream()
			.map(r -> new BriefHandoffDto(number(r[0]), (String) r[1], (String) r[2], (String) r[3], (String) r[4], (String) r[5],
					(String) r[6], number(r[7]), itemIds.getOrDefault(number(r[0]), List.of())))
			.toList();
	}

	@Transactional(readOnly = true)
	public int countHandoffs(String project, String role, long since) {
		return (int) number(query("SELECT count(*) FROM work_logs WHERE project = ? AND next_role = ? AND created_at >= ?", project,
				role, since).getSingleResult());
	}

	@Transactional(readOnly = true)
	public List<BriefLogDto> recentLogs(String project, String role, long since, int limit) {
		return rows("SELECT id, author, agent_role, summary, created_at FROM work_logs WHERE project = ? AND created_at >= ? "
				+ "AND (next_role IS NULL OR next_role <> ?) ORDER BY created_at DESC, id DESC LIMIT ?", project, since, role,
				limit)
			.stream()
			.map(r -> new BriefLogDto(number(r[0]), (String) r[1], (String) r[2], (String) r[3], number(r[4])))
			.toList();
	}

	@Transactional(readOnly = true)
	public int countRecentLogs(String project, String role, long since) {
		return (int) number(query("SELECT count(*) FROM work_logs WHERE project = ? AND created_at >= ? "
				+ "AND (next_role IS NULL OR next_role <> ?)", project, since, role).getSingleResult());
	}

	/** from부터 to 앞까지 남은 작업 기록의 번호. 번호 순이다. */
	@Transactional(readOnly = true)
	public List<Long> logIds(String project, long from, long to) {
		List<?> ids = query("SELECT id FROM work_logs WHERE project = ? AND created_at >= ? AND created_at < ? ORDER BY id", project,
				from, to)
			.getResultList();
		return ids.stream().map(BriefRepository::number).toList();
	}

	@Transactional(readOnly = true)
	public List<ItemLineDto> binding(String project, String role) {
		return lines(project, role, BINDING, null);
	}

	/** 지켜야 할 것 가운데 지키는 수단(린트, 시험, 훅)이 정해진 항목. 번호 순이다. */
	@Transactional(readOnly = true)
	public List<BriefGuardDto> bindingGuards(String project, String role) {
		return rows("SELECT i.id, i.guard_kind, i.guard_check" + from(BINDING) + " AND i.guard_kind IS NOT NULL ORDER BY i.id",
				project, role)
			.stream()
			.map(r -> new BriefGuardDto(number(r[0]), (String) r[1], (String) r[2]))
			.toList();
	}

	/** 지켜야 할 것 가운데 since 뒤에 승인되거나 바뀐 항목의 번호. brief는 이 항목만 요약까지 싣는다. */
	@Transactional(readOnly = true)
	public Set<Long> bindingChangedSince(String project, String role, long since) {
		List<?> ids = query("SELECT i.id" + from(BINDING) + " AND i.updated_at >= ?", project, role, since).getResultList();
		return ids.stream().map(BriefRepository::number).collect(Collectors.toSet());
	}

	@Transactional(readOnly = true)
	public List<ItemLineDto> reference(String project, String role, int limit) {
		return lines(project, role, REFERENCE, limit);
	}

	@Transactional(readOnly = true)
	public int countReference(String project, String role) {
		return (int) number(query("SELECT count(*)" + from(REFERENCE), project, role).getSingleResult());
	}

	@Transactional(readOnly = true)
	public List<ItemLineDto> pending(String project, String role, int limit) {
		return lines(project, role, PENDING, limit);
	}

	@Transactional(readOnly = true)
	public BriefWaitingDto waiting(String project, String role) {
		Object[] r = (Object[]) query("SELECT count(*) AS waiting, min(i.created_at) AS oldest" + from(PENDING), project, role)
			.getSingleResult();
		return new BriefWaitingDto((int) number(r[0]), (r[1] == null) ? null : number(r[1]));
	}

	private List<ItemLineDto> lines(String project, String role, String condition, Integer limit) {
		StringBuilder sql = new StringBuilder("SELECT i.id, i.kind, i.status, i.title, i.summary")
			.append(from(condition))
			.append(" ORDER BY i.updated_at DESC, i.id DESC");
		List<Object> params = new ArrayList<>(List.of(project, role));
		if (limit != null) {
			sql.append(" LIMIT ?");
			params.add(limit);
		}
		return rows(sql.toString(), params.toArray()).stream()
			.map(r -> new ItemLineDto(number(r[0]), (String) r[1], (String) r[2], (String) r[3], (String) r[4]))
			.toList();
	}

	private static String from(String condition) {
		return " FROM items i JOIN kinds k ON k.project = i.project AND k.`key` = i.kind WHERE i.project = ? AND "
				+ "k.is_setting = 0 AND " + condition + " AND EXISTS (SELECT 1 FROM item_roles r JOIN roles o ON o.project = r.project "
				+ "AND o.`key` = r.role WHERE r.item_id = i.id AND (r.role = ? OR o.for_all = 1))";
	}

}
