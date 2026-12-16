package garlic.skillsuggest.repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.EntityManager;

import garlic.item.entity.ItemStatus;
import garlic.skillsuggest.dto.RecommendationView;
import garlic.skillsuggest.entity.SettingRecommendationEntity;
import garlic.skillsuggest.entity.SkillSearchEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class SkillSuggestRepository {

	private static final String SWITCH = "SELECT suggest_skills FROM roles WHERE project = :project AND `key` = :role "
			+ "AND active = 1";

	private static final String SETTING_KIND = "SELECT `key` FROM kinds WHERE project = :project AND is_setting = 1 "
			+ "AND active = 1 ORDER BY `key`";

	private static final String SETTING_BODIES = "SELECT i.body FROM items i JOIN kinds k ON k.project = i.project "
			+ "AND k.`key` = i.kind WHERE i.project = :project AND k.is_setting = 1 AND i.status IN ('" + ItemStatus.VALID
			+ "', '" + ItemStatus.REVIEW + "')";

	private static final String SOURCES = "SELECT concat(owner, '/', repo, '/', path) FROM setting_recommendations "
			+ "WHERE project = :project";

	private final EntityManager entities;

	SkillSuggestRepository(EntityManager entities) {
		this.entities = entities;
	}

	/** 켜 둔 파트면 그 파트의 스킬 추천 스위치. 없거나 꺼 둔 파트면 빈 값이다. */
	@Transactional(readOnly = true)
	public Optional<Boolean> suggests(String project, String role) {
		List<?> rows = this.entities.createNativeQuery(SWITCH)
			.setParameter("project", project)
			.setParameter("role", role)
			.getResultList();
		return rows.isEmpty() ? Optional.empty() : Optional.of(((Number) rows.get(0)).intValue() == 1);
	}

	/** 켜 둔 AI 세팅 종류 가운데 키가 앞선 것. 추천은 이 종류의 항목으로 들어간다. */
	@Transactional(readOnly = true)
	public Optional<String> settingKind(String project) {
		List<?> rows = this.entities.createNativeQuery(SETTING_KIND).setParameter("project", project).getResultList();
		return rows.isEmpty() ? Optional.empty() : Optional.of((String) rows.get(0));
	}

	/** 유효하거나 검토 대기인 AI 세팅의 본문들. 이미 적힌 스킬을 다시 추천하지 않으려고 본다. */
	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<String> settingBodies(String project) {
		return this.entities.createNativeQuery(SETTING_BODIES).setParameter("project", project).getResultList();
	}

	/** 이미 추천한 출처. 승인, 검토 대기, 반려 모두 든다. owner/repo/path 모양이다. */
	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Set<String> recommendedSources(String project) {
		return new HashSet<>(this.entities.createNativeQuery(SOURCES).setParameter("project", project).getResultList());
	}

	@Transactional(readOnly = true)
	public long searchesSince(String project, long since) {
		return this.entities
			.createQuery("select count(s) from SkillSearchEntity s where s.project = :project and s.searchedAt >= :since",
					Long.class)
			.setParameter("project", project)
			.setParameter("since", since)
			.getSingleResult();
	}

	@Transactional(readOnly = true)
	public long recommendationsSince(String project, long since) {
		return this.entities
			.createQuery("select count(r) from SettingRecommendationEntity r where r.project = :project "
					+ "and r.createdAt >= :since", Long.class)
			.setParameter("project", project)
			.setParameter("since", since)
			.getSingleResult();
	}

	@Transactional
	public void saveSearch(SkillSearchEntity search) {
		this.entities.persist(search);
	}

	/** 항목을 넣는 트랜잭션 안에서 부른다. 같은 출처가 이미 있으면 DB가 거절한다. */
	public void saveRecommendation(SettingRecommendationEntity recommendation) {
		this.entities.persist(recommendation);
		this.entities.flush();
	}

	/** 주어진 항목 번호마다 추천 출처. 추천으로 올라오지 않은 항목은 빠진다. */
	@Transactional(readOnly = true)
	public Map<Long, RecommendationView> recommendations(String project, Collection<Long> itemIds) {
		if (itemIds.isEmpty()) {
			return Map.of();
		}
		Map<Long, RecommendationView> found = new HashMap<>();
		this.entities
			.createQuery("select r from SettingRecommendationEntity r where r.project = :project and r.itemId in :ids",
					SettingRecommendationEntity.class)
			.setParameter("project", project)
			.setParameter("ids", itemIds)
			.getResultList()
			.forEach(row -> found.put(row.itemId(), row.toView()));
		return found;
	}

	@Transactional(readOnly = true)
	public Optional<RecommendationView> recommendation(String project, long itemId) {
		SettingRecommendationEntity found = this.entities.find(SettingRecommendationEntity.class, itemId);
		return Optional.ofNullable(found).filter(row -> row.project().equals(project)).map(SettingRecommendationEntity::toView);
	}

}
