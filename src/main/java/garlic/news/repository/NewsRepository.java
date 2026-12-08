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

	@Transactional(readOnly = true)
	public List<NewsItemChangeDto> itemChanges(String project, long since, long now) {
		List<NewsItemChangeDto> found = new ArrayList<>();
		for (Object one : this.entities
			.createNativeQuery("SELECT h.id, h.item_id, h.`change`, h.changed_by, h.changed_at, i.title FROM item_history h "
					+ "JOIN items i ON i.id = h.item_id WHERE i.project = ?1 AND h.`change` IN ('approve', 'reject') "
					+ "AND h.changed_at > ?2 AND h.changed_at <= ?3 ORDER BY h.changed_at, h.id")
			.setParameter(1, project)
			.setParameter(2, since)
			.setParameter(3, now)
			.getResultList()) {
			Object[] r = (Object[]) one;
			found.add(new NewsItemChangeDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], number(r[4]),
					(String) r[5]));
		}
		return found;
	}

	@Transactional(readOnly = true)
	public List<NewsTaskChangeDto> taskChanges(String project, long since, long now) {
		List<NewsTaskChangeDto> found = new ArrayList<>();
		for (Object one : this.entities
			.createNativeQuery("SELECT h.id, h.task_id, h.`change`, h.changed_by, h.changed_at, t.title, t.role, t.assignee "
					+ "FROM task_history h JOIN tasks t ON t.id = h.task_id WHERE t.project = ?1 "
					+ "AND h.`change` IN ('create', 'take', 'release', 'done', 'drop') "
					+ "AND h.changed_at > ?2 AND h.changed_at <= ?3 ORDER BY h.changed_at, h.id")
			.setParameter(1, project)
			.setParameter(2, since)
			.setParameter(3, now)
			.getResultList()) {
			Object[] r = (Object[]) one;
			found.add(new NewsTaskChangeDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], number(r[4]),
					(String) r[5], (String) r[6], (String) r[7]));
		}
		return found;
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

}
