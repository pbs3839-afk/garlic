package garlic.news.repository;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.EntityManager;

import garlic.news.dto.NewsItemChangeDto;
import garlic.news.dto.NewsTaskChangeDto;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class NewsRepository {

	private final EntityManager entities;

	NewsRepository(EntityManager entities) {
		this.entities = entities;
	}

	private static final String ITEM_CHANGES = " FROM item_history h JOIN items i ON i.id = h.item_id WHERE i.project = ?1 "
			+ "AND h.`change` IN ('approve', 'reject') AND h.changed_at > ?2 AND h.changed_at <= ?3";

	private static final String TASK_CHANGES = " FROM task_history h JOIN tasks t ON t.id = h.task_id WHERE t.project = ?1 "
			+ "AND h.`change` IN ('create', 'take', 'release', 'done', 'drop') AND h.changed_at > ?2 AND h.changed_at <= ?3";

	/** 항목의 승인과 반려 가운데 새것부터 limit개. */
	@Transactional(readOnly = true)
	public List<NewsItemChangeDto> itemChanges(String project, long since, long now, int limit) {
		List<NewsItemChangeDto> found = new ArrayList<>();
		for (Object one : this.entities
			.createNativeQuery("SELECT h.id, h.item_id, h.`change`, h.changed_by, h.changed_at, i.title, i.author"
					+ ITEM_CHANGES + " ORDER BY h.changed_at DESC, h.id DESC LIMIT ?4")
			.setParameter(1, project)
			.setParameter(2, since)
			.setParameter(3, now)
			.setParameter(4, limit)
			.getResultList()) {
			Object[] r = (Object[]) one;
			found.add(new NewsItemChangeDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], number(r[4]),
					(String) r[5], (String) r[6]));
		}
		return found;
	}

	@Transactional(readOnly = true)
	public int countItemChanges(String project, long since, long now) {
		return count("SELECT count(*)" + ITEM_CHANGES, project, since, now);
	}

	/** 할 일의 바뀜 가운데 새것부터 limit개. */
	@Transactional(readOnly = true)
	public List<NewsTaskChangeDto> taskChanges(String project, long since, long now, int limit) {
		List<NewsTaskChangeDto> found = new ArrayList<>();
		for (Object one : this.entities
			.createNativeQuery("SELECT h.id, h.task_id, h.`change`, h.changed_by, h.changed_at, t.title, t.role, t.assignee"
					+ TASK_CHANGES + " ORDER BY h.changed_at DESC, h.id DESC LIMIT ?4")
			.setParameter(1, project)
			.setParameter(2, since)
			.setParameter(3, now)
			.setParameter(4, limit)
			.getResultList()) {
			Object[] r = (Object[]) one;
			found.add(new NewsTaskChangeDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], number(r[4]),
					(String) r[5], (String) r[6], (String) r[7]));
		}
		return found;
	}

	@Transactional(readOnly = true)
	public int countTaskChanges(String project, long since, long now) {
		return count("SELECT count(*)" + TASK_CHANGES, project, since, now);
	}

	private int count(String sql, String project, long since, long now) {
		return (int) number(this.entities.createNativeQuery(sql)
			.setParameter(1, project)
			.setParameter(2, since)
			.setParameter(3, now)
			.getSingleResult());
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

}
