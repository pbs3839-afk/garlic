package garlic.item.repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import garlic.common.SqlText;
import garlic.item.dto.GuardDto;
import garlic.item.dto.ItemChangeDto;
import garlic.item.dto.ItemDto;
import garlic.item.dto.ItemLineDto;
import garlic.item.dto.ItemPageDto;
import garlic.item.dto.ItemRowDto;
import garlic.item.dto.ItemSearchDto;
import garlic.item.dto.ItemTextDto;
import garlic.item.dto.NewItemDto;
import garlic.item.dto.SettingItemDto;
import garlic.item.entity.ItemEntity;
import garlic.item.entity.ItemHistoryEntity;
import garlic.item.entity.ItemRoleEntity;
import garlic.item.entity.ItemStatus;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ItemRepository {

	public static final String AGENT = "agent";

	public static final String HUMAN = "human";

	public static final String HISTORY = "INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at) "
			+ "SELECT id, ?, updated_by, updated_via, JSON_OBJECT('title', title, 'kind', kind, 'status', status, "
			+ "'summary', summary, 'body', body, 'reason', reason, 'approved_by', approved_by, 'replaces', replaces, "
			+ "'replaced_by', replaced_by, 'guard_kind', guard_kind, 'guard_check', guard_check), updated_at FROM items WHERE id = ?";

	private static final String APPROVED_SETTING = "i.status = '" + ItemStatus.VALID + "' AND i.approved_by IS NOT NULL";

	private static final String NOT_APPROVED_SETTING = "(i.status = '" + ItemStatus.REVIEW + "' OR (i.status = '"
			+ ItemStatus.VALID + "' AND i.approved_by IS NULL))";

	private static String like(String column, String param) {
		return "collate(" + column + " as utf8mb4_0900_ai_ci) like :" + param + " escape '!'";
	}

	private static final int MAX_SEARCH_WORDS = 8;

	private static List<String> searchWords(String query) {
		return Arrays.stream(query.toLowerCase(Locale.ROOT).split("(?U)\\s+"))
			.filter(word -> !word.isEmpty())
			.distinct()
			.toList();
	}

	private static List<String> usedWords(List<String> words) {
		return words.subList(0, Math.min(words.size(), MAX_SEARCH_WORDS));
	}

	private static String hasWord(int index) {
		String param = "q" + index;
		return "(" + like("i.title", param) + " or " + like("i.summary", param) + " or " + like("i.body", param) + ")";
	}

	private static String eachWord(List<String> words, IntFunction<String> part, String joiner) {
		return IntStream.range(0, words.size()).mapToObj(part).collect(Collectors.joining(joiner));
	}

	private static void setWords(TypedQuery<?> query, List<String> words) {
		for (int i = 0; i < words.size(); i++) {
			query.setParameter("q" + i, "%" + SqlText.escapeLike(words.get(i)) + "%");
		}
	}

	private final ItemJpaRepository items;

	private final EntityManager entities;

	ItemRepository(ItemJpaRepository items, EntityManager entities) {
		this.items = items;
		this.entities = entities;
	}

	@Transactional(readOnly = true)
	public Optional<ItemDto> find(String project, long id) {
		List<String> roles = this.items.findRoles(id, project).stream().map(ItemRoleEntity::role).toList();
		return this.items.findByIdAndProject(id, project).map(item -> item.toItem(roles));
	}

	@Transactional(readOnly = true)
	public Optional<Long> validWithTitle(String project, String title) {
		return this.items.findValidIdWithTitle(project, title);
	}

	/** 이 항목을 대신하는 유효 항목의 번호. 유효 항목 가운데 한 항목을 대신하는 것은 하나뿐이다(uq_items_valid_replaces). */
	@Transactional(readOnly = true)
	public Optional<Long> validReplacing(String project, long replaces) {
		return this.items.findValidIdReplacing(project, replaces);
	}

	@Transactional
	public long insert(NewItemDto item) {
		return insert(item, AGENT);
	}

	@Transactional
	public long insert(NewItemDto item, String via) {
		long id = this.items.saveAndFlush(new ItemEntity(item, via)).id();
		history(id, "create");
		for (String role : item.roles()) {
			this.entities.persist(new ItemRoleEntity(id, item.project(), role));
		}
		this.entities.flush();
		return id;
	}

	@Transactional
	public int retireByAgent(String project, long id, long replacedBy, String by, long now) {
		Optional<String> before = this.items.lockStatus(id, project);
		int changed = this.items.retireByAgent(project, id, replacedBy, by, now);
		if (changed > 0) {
			history(id, change(before.orElseThrow(), ItemStatus.RETIRED));
		}
		return changed;
	}

	@Transactional
	public int retireByHuman(String project, long id, long readAt, String by, long now) {
		Optional<String> before = this.items.lockStatus(id, project);
		int changed = this.items.retireByHuman(project, id, readAt, by, now);
		if (changed > 0) {
			history(id, change(before.orElseThrow(), ItemStatus.RETIRED));
		}
		return changed;
	}

	private void history(long id, String change) {
		this.entities.createNativeQuery(HISTORY).setParameter(1, change).setParameter(2, id).executeUpdate();
	}

	private static String change(String before, String after) {
		if (ItemStatus.REVIEW.equals(before) && ItemStatus.VALID.equals(after)) {
			return "approve";
		}
		if (ItemStatus.REVIEW.equals(before) && ItemStatus.RETIRED.equals(after)) {
			return "reject";
		}
		if (ItemStatus.VALID.equals(before) && ItemStatus.RETIRED.equals(after)) {
			return "retire";
		}
		return "edit";
	}

	/** 사람이 승인해서 따르는 중인 항목(지켜야 할 것)인지. */
	@Transactional(readOnly = true)
	public boolean isBinding(String project, long id) {
		return this.items.findByIdAndProject(id, project)
			.map(item -> item.toItem(List.of()))
			.filter(item -> ItemStatus.VALID.equals(item.status()) && item.approvedBy() != null)
			.isPresent();
	}

	@Transactional(readOnly = true)
	public List<Long> existing(String project, List<Long> ids) {
		return ids.isEmpty() ? List.of() : this.items.findExistingIds(project, ids);
	}

	@Transactional(readOnly = true)
	public ItemSearchDto search(String project, String query, String kind, String role, String status, int limit) {
		List<String> given = searchWords(query);
		List<String> words = usedWords(given);
		List<String> unused = given.subList(words.size(), given.size());
		if (words.isEmpty()) {
			return new ItemSearchDto(List.of(), true, unused);
		}
		List<ItemLineDto> all = search(project, words, " and ", "", kind, role, status, limit);
		if (!all.isEmpty() || words.size() < 2) {
			return new ItemSearchDto(all, true, unused);
		}
		String mostWordsFirst = eachWord(words, i -> "(case when " + hasWord(i) + " then 1 else 0 end)", " + ") + " desc, ";
		return new ItemSearchDto(search(project, words, " or ", mostWordsFirst, kind, role, status, limit), false,
				unused);
	}

	private List<ItemLineDto> search(String project, List<String> words, String joiner, String order, String kind,
			String role, String status, int limit) {
		StringBuilder jpql = new StringBuilder("select i from ItemEntity i where i.project = :project and i.status = :status "
				+ "and (" + eachWord(words, ItemRepository::hasWord, joiner) + ")");
		if (kind != null) {
			jpql.append(" and i.kind = :kind");
		}
		if (role != null) {
			jpql.append(" and exists (select 1 from ItemRoleEntity r where r.itemId = i.id and r.role = :role)");
		}
		jpql.append(" order by ").append(order).append("i.updatedAt desc, i.id desc");
		TypedQuery<ItemEntity> found = this.entities.createQuery(jpql.toString(), ItemEntity.class)
			.setParameter("project", project)
			.setParameter("status", status);
		setWords(found, words);
		if (kind != null) {
			found.setParameter("kind", kind);
		}
		if (role != null) {
			found.setParameter("role", role);
		}
		return found.setMaxResults(limit).getResultList().stream().map(ItemEntity::toLine).toList();
	}

	@Transactional(readOnly = true)
	public List<ItemLineDto> similarValid(String project, String kind, List<String> words, long exceptId, int limit) {
		if (words.isEmpty()) {
			return List.of();
		}
		StringBuilder jpql = new StringBuilder("select i from ItemEntity i where i.project = :project and i.kind = :kind "
				+ "and i.status = '" + ItemStatus.VALID + "' and i.id <> :except and (");
		for (int i = 0; i < words.size(); i++) {
			jpql.append((i == 0) ? "" : " or ").append(like("i.title", "w" + i));
		}
		jpql.append(") order by i.updatedAt desc, i.id desc");
		TypedQuery<ItemEntity> found = this.entities.createQuery(jpql.toString(), ItemEntity.class)
			.setParameter("project", project)
			.setParameter("kind", kind)
			.setParameter("except", exceptId);
		for (int i = 0; i < words.size(); i++) {
			found.setParameter("w" + i, "%" + SqlText.escapeLike(words.get(i)) + "%");
		}
		return found.setMaxResults(limit).getResultList().stream().map(ItemEntity::toLine).toList();
	}

	/**
	 * 검색 서버에 보낼 후보. 상태, 종류, 역할로만 거르고 최근에 바뀐 것부터 limit개다. 낱말로는 거르지 않는다(검색 서버가 순서를 정한다).
	 */
	@Transactional(readOnly = true)
	public List<ItemTextDto> searchCandidates(String project, String kind, String role, String status, int limit) {
		StringBuilder jpql = new StringBuilder("select i from ItemEntity i where i.project = :project and i.status = :status");
		if (kind != null) {
			jpql.append(" and i.kind = :kind");
		}
		if (role != null) {
			jpql.append(" and exists (select 1 from ItemRoleEntity r where r.itemId = i.id and r.role = :role)");
		}
		jpql.append(" order by i.updatedAt desc, i.id desc");
		TypedQuery<ItemEntity> found = this.entities.createQuery(jpql.toString(), ItemEntity.class)
			.setParameter("project", project)
			.setParameter("status", status);
		if (kind != null) {
			found.setParameter("kind", kind);
		}
		if (role != null) {
			found.setParameter("role", role);
		}
		return found.setMaxResults(limit).getResultList().stream().map(ItemEntity::toText).toList();
	}

	/** 비슷한 유효 항목을 검색 서버로 찾을 때의 후보. 같은 종류의 유효 항목 가운데 최근에 바뀐 것부터 limit개다. */
	@Transactional(readOnly = true)
	public List<ItemTextDto> similarCandidates(String project, String kind, long exceptId, int limit) {
		return this.entities
			.createQuery("select i from ItemEntity i where i.project = :project and i.kind = :kind and i.status = '"
					+ ItemStatus.VALID + "' and i.id <> :except order by i.updatedAt desc, i.id desc", ItemEntity.class)
			.setParameter("project", project)
			.setParameter("kind", kind)
			.setParameter("except", exceptId)
			.setMaxResults(limit)
			.getResultList()
			.stream()
			.map(ItemEntity::toText)
			.toList();
	}

	/** 승인 대기 항목 전부, 오래된 것부터. 역할도 한 번에 읽는다(항목마다 읽지 않는다). */
	@Transactional(readOnly = true)
	public List<ItemDto> waiting(String project) {
		List<ItemEntity> rows = this.entities
			.createQuery("select i from ItemEntity i where i.project = :project and i.status = '" + ItemStatus.REVIEW
					+ "' order by i.createdAt, i.id", ItemEntity.class)
			.setParameter("project", project)
			.getResultList();
		Map<Long, List<String>> roles = rolesOf(rows);
		return rows.stream().map(row -> row.toItem(roles.getOrDefault(row.id(), List.of()))).toList();
	}

	/** 번호로 여러 항목을 한 번에 읽는다. 역할은 싣지 않는다. 이 프로젝트에 없는 번호는 빠진다. */
	@Transactional(readOnly = true)
	public Map<Long, ItemDto> withoutRoles(String project, Collection<Long> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		Map<Long, ItemDto> found = new HashMap<>();
		this.entities
			.createQuery("select i from ItemEntity i where i.project = :project and i.id in :ids", ItemEntity.class)
			.setParameter("project", project)
			.setParameter("ids", ids)
			.getResultList()
			.forEach(row -> found.put(row.id(), row.toItem(List.of())));
		return found;
	}

	private Map<Long, List<String>> rolesOf(List<ItemEntity> rows) {
		Map<Long, List<String>> roles = new HashMap<>();
		if (!rows.isEmpty()) {
			for (ItemRoleEntity link : this.items.findRolesOf(rows.stream().map(ItemEntity::id).toList())) {
				roles.computeIfAbsent(link.itemId(), id -> new ArrayList<>()).add(link.role());
			}
		}
		return roles;
	}

	@Transactional(readOnly = true)
	public int countWaiting(String project) {
		return this.entities
			.createQuery("select count(i) from ItemEntity i where i.project = :project and i.status = '" + ItemStatus.REVIEW
					+ "'", Long.class)
			.setParameter("project", project)
			.getSingleResult()
			.intValue();
	}

	/** 승인 대기 항목 가운데 오래된 것부터 limit개. 첫 화면 요약용이라 역할은 싣지 않는다. */
	@Transactional(readOnly = true)
	public List<ItemRowDto> oldestWaiting(String project, int limit) {
		return this.entities
			.createQuery("select i from ItemEntity i where i.project = :project and i.status = '" + ItemStatus.REVIEW
					+ "' order by i.createdAt, i.id", ItemEntity.class)
			.setParameter("project", project)
			.setMaxResults(limit)
			.getResultList()
			.stream()
			.map(row -> row.toRow(List.of()))
			.toList();
	}

	@Transactional
	public int approve(String project, long id, long readAt, String by, long now) {
		return written(this.items.approve(project, id, readAt, by, now), id, "approve");
	}

	@Transactional
	public int retireForReplacement(String project, long id, long replacedBy, String by, long now) {
		return written(this.items.retireForReplacement(project, id, replacedBy, by, now), id, "retire");
	}

	@Transactional
	public int reject(String project, long id, long readAt, String by, long now) {
		return written(this.items.reject(project, id, readAt, by, now), id, "reject");
	}

	@Transactional
	public int edit(String project, long id, long readAt, String title, String summary, String by, long now) {
		return written(this.items.edit(project, id, readAt, title, summary, by, now), id, "edit");
	}

	/** 사람이 유효한 지켜야 할 것의 지키는 수단을 바꾼다. guard가 null이면 기계 검사 없음(글 규칙)으로 돌린다. */
	@Transactional
	public int setGuard(String project, long id, long readAt, GuardDto guard, String by, long now) {
		String kind = (guard == null) ? null : guard.kind();
		String check = (guard == null) ? null : guard.check();
		return written(this.items.setGuard(project, id, readAt, kind, check, by, now), id, "guard");
	}

	@Transactional
	public void replaceRoles(String project, long id, List<String> roles) {
		this.items.deleteRoles(id, project);
		for (String role : roles) {
			this.entities.persist(new ItemRoleEntity(id, project, role));
		}
		this.entities.flush();
	}

	private int written(int changed, long id, String change) {
		if (changed > 0) {
			history(id, change);
		}
		return changed;
	}

	@Transactional(readOnly = true)
	public ItemPageDto page(String project, String status, String kind, String role, String query, int offset,
			int limit) {
		StringBuilder where = new StringBuilder(" from ItemEntity i where i.project = :project");
		if (status != null) {
			where.append(" and i.status = :status");
		}
		if (kind != null) {
			where.append(" and i.kind = :kind");
		}
		if (role != null) {
			where.append(" and exists (select 1 from ItemRoleEntity r where r.itemId = i.id and r.role = :role)");
		}
		List<String> words = (query == null) ? List.of() : usedWords(searchWords(query));
		if (!words.isEmpty()) {
			where.append(" and ").append(eachWord(words, ItemRepository::hasWord, " and "));
		}
		TypedQuery<Long> count = this.entities.createQuery("select count(i)" + where, Long.class);
		TypedQuery<ItemEntity> page = this.entities
			.createQuery("select i" + where + " order by i.updatedAt desc, i.id desc", ItemEntity.class);
		for (TypedQuery<?> q : List.of(count, page)) {
			q.setParameter("project", project);
			if (status != null) {
				q.setParameter("status", status);
			}
			if (kind != null) {
				q.setParameter("kind", kind);
			}
			if (role != null) {
				q.setParameter("role", role);
			}
			setWords(q, words);
		}
		int total = count.getSingleResult().intValue();
		List<ItemEntity> rows = page.setFirstResult(offset).setMaxResults(limit).getResultList();
		Map<Long, List<String>> roles = rolesOf(rows);
		return new ItemPageDto(total, rows.stream().map(row -> row.toRow(roles.getOrDefault(row.id(), List.of()))).toList());
	}

	@Transactional(readOnly = true)
	public List<ItemChangeDto> changes(long itemId) {
		return this.items.findHistory(itemId).stream().map(ItemHistoryEntity::toChange).toList();
	}

	@Transactional(readOnly = true)
	public List<SettingItemDto> approvedSettings(String project, String role) {
		List<Object[]> rows = settingRows("SELECT i.id, i.kind, i.title, i.summary, i.body" + settingsFrom(APPROVED_SETTING)
				+ " ORDER BY i.title, i.id", project, role);
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<Long, List<String>> roles = new HashMap<>();
		for (ItemRoleEntity link : this.items.findRolesOf(rows.stream().map(r -> ((Number) r[0]).longValue()).toList())) {
			roles.computeIfAbsent(link.itemId(), id -> new ArrayList<>()).add(link.role());
		}
		return rows.stream()
			.map(r -> {
				long id = ((Number) r[0]).longValue();
				return new SettingItemDto(id, (String) r[1], (String) r[2], (String) r[3], (String) r[4],
						roles.getOrDefault(id, List.of()));
			})
			.toList();
	}

	@Transactional(readOnly = true)
	public List<ItemLineDto> notApprovedSettings(String project, String role) {
		return settingRows("SELECT i.id, i.kind, i.status, i.title, i.summary" + settingsFrom(NOT_APPROVED_SETTING)
				+ " ORDER BY i.created_at, i.id", project, role)
			.stream()
			.map(r -> new ItemLineDto(((Number) r[0]).longValue(), (String) r[1], (String) r[2], (String) r[3],
					(String) r[4]))
			.toList();
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> settingRows(String sql, String project, String role) {
		return this.entities.createNativeQuery(sql)
			.setParameter("project", project)
			.setParameter("role", role)
			.getResultList();
	}

	private static String settingsFrom(String condition) {
		return " FROM items i JOIN kinds k ON k.project = i.project AND k.`key` = i.kind "
				+ "WHERE i.project = :project AND k.is_setting = 1 AND " + condition
				+ " AND EXISTS (SELECT 1 FROM item_roles r JOIN roles o ON o.project = r.project "
				+ "AND o.`key` = r.role WHERE r.item_id = i.id AND (r.role = :role OR o.for_all = 1))";
	}

	@Transactional(readOnly = true)
	public long countCreatedSince(String project, long since) {
		return this.items.countByProjectAndCreatedAtGreaterThanEqual(project, since);
	}

}
