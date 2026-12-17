package garlic.settingchoice.repository;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.EntityManager;

import garlic.item.entity.ItemStatus;
import garlic.settingchoice.dto.SettingGroupDto;
import garlic.settingchoice.dto.SettingOptionDto;
import garlic.settingchoice.dto.SettingPickDto;
import garlic.settingchoice.dto.SettingRules;

import org.springframework.stereotype.Repository;

/**
 * 세팅의 쓰임(필수, 선택), 선택 세팅 묶음, 고른 기록. 줄은 지우지 않는다(0032).
 * 트랜잭션은 서비스가 열고, 바꾸는 트랜잭션은 맨 앞에서 프로젝트 줄을 잠근다(SeatRepository.lockProject).
 */
@Repository
public class SettingChoiceRepository {

	/** 세팅 종류의 항목 하나. 승인 전 항목도 준다. */
	public record SettingItem(long id, String title, String status, boolean approved) {

		public boolean usable() {
			return ItemStatus.VALID.equals(this.status) && this.approved;
		}

	}

	private static final String LIVE_OPTIONAL = "SELECT o.item_id, o.group_id FROM setting_options o "
			+ "JOIN items i ON i.id = o.item_id AND i.project = o.project "
			+ "WHERE o.project = :project AND o.mode = '" + SettingRules.OPTIONAL + "' AND i.status = '" + ItemStatus.VALID
			+ "' AND i.approved_by IS NOT NULL";

	private final EntityManager entities;

	SettingChoiceRepository(EntityManager entities) {
		this.entities = entities;
	}

	/** 주어진 번호 가운데 세팅 종류(kinds.is_setting)의 항목 번호. */
	public Set<Long> settingIds(String project, Collection<Long> ids) {
		if (ids.isEmpty()) {
			return Set.of();
		}
		Set<Long> found = new HashSet<>();
		for (Object id : this.entities
			.createNativeQuery("SELECT i.id FROM items i JOIN kinds k ON k.project = i.project AND k.`key` = i.kind "
					+ "WHERE i.project = :project AND i.id IN (:ids) AND k.is_setting = 1")
			.setParameter("project", project)
			.setParameter("ids", ids)
			.getResultList()) {
			found.add(((Number) id).longValue());
		}
		return found;
	}

	public Optional<SettingItem> settingItem(String project, long id) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT i.id, i.title, i.status, i.approved_by IS NOT NULL FROM items i "
					+ "JOIN kinds k ON k.project = i.project AND k.`key` = i.kind "
					+ "WHERE i.project = :project AND i.id = :id AND k.is_setting = 1")
			.setParameter("project", project)
			.setParameter("id", id)
			.getResultList();
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		Object[] row = (Object[]) rows.get(0);
		return Optional.of(new SettingItem(number(row[0]), (String) row[1], (String) row[2], number(row[3]) == 1));
	}

	public List<SettingGroupDto> groups(String project) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT id, label, pick FROM setting_groups WHERE project = :project ORDER BY label, id")
			.setParameter("project", project)
			.getResultList();
		List<SettingGroupDto> found = new ArrayList<>();
		for (Object row : rows) {
			Object[] cells = (Object[]) row;
			found.add(new SettingGroupDto(number(cells[0]), (String) cells[1], (String) cells[2]));
		}
		return found;
	}

	public Optional<SettingGroupDto> group(String project, long id) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT id, label, pick FROM setting_groups WHERE project = :project AND id = :id")
			.setParameter("project", project)
			.setParameter("id", id)
			.getResultList();
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		Object[] cells = (Object[]) rows.get(0);
		return Optional.of(new SettingGroupDto(number(cells[0]), (String) cells[1], (String) cells[2]));
	}

	public boolean labelTaken(String project, String label, Long except) {
		Number count = (Number) this.entities
			.createNativeQuery("SELECT count(*) FROM setting_groups WHERE project = :project AND label = :label "
					+ "AND id <> :except")
			.setParameter("project", project)
			.setParameter("label", label)
			.setParameter("except", except == null ? -1L : except)
			.getSingleResult();
		return count.longValue() > 0;
	}

	public long insertGroup(String project, String label, String pick, String by, long now) {
		this.entities
			.createNativeQuery("INSERT INTO setting_groups(project, label, pick, created_by, created_at, updated_by, updated_at) "
					+ "VALUES (:project, :label, :pick, :by, :now, :by, :now)")
			.setParameter("project", project)
			.setParameter("label", label)
			.setParameter("pick", pick)
			.setParameter("by", by)
			.setParameter("now", now)
			.executeUpdate();
		return number(this.entities.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult());
	}

	public int updateGroup(String project, long id, String label, String pick, String by, long now) {
		return this.entities
			.createNativeQuery("UPDATE setting_groups SET label = :label, pick = :pick, updated_by = :by, updated_at = :now "
					+ "WHERE project = :project AND id = :id")
			.setParameter("label", label)
			.setParameter("pick", pick)
			.setParameter("by", by)
			.setParameter("now", now)
			.setParameter("project", project)
			.setParameter("id", id)
			.executeUpdate();
	}

	/** 쓰임이 적힌 세팅 모두. 줄이 없는 세팅은 필수다. */
	public List<SettingOptionDto> options(String project) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT item_id, mode, group_id FROM setting_options WHERE project = :project ORDER BY item_id")
			.setParameter("project", project)
			.getResultList();
		List<SettingOptionDto> found = new ArrayList<>();
		for (Object row : rows) {
			Object[] cells = (Object[]) row;
			found.add(new SettingOptionDto(number(cells[0]), (String) cells[1],
					cells[2] == null ? null : number(cells[2])));
		}
		return found;
	}

	public Optional<SettingOptionDto> option(String project, long itemId) {
		return options(project).stream().filter(option -> option.itemId() == itemId).findFirst();
	}

	public void setOption(String project, long itemId, String mode, Long groupId, String by, long now) {
		this.entities
			.createNativeQuery("INSERT INTO setting_options(item_id, project, mode, group_id, updated_by, updated_at) "
					+ "VALUES (:item, :project, :mode, :group, :by, :now) AS fresh "
					+ "ON DUPLICATE KEY UPDATE mode = fresh.mode, group_id = fresh.group_id, updated_by = fresh.updated_by, "
					+ "updated_at = fresh.updated_at")
			.setParameter("item", itemId)
			.setParameter("project", project)
			.setParameter("mode", mode)
			.setParameter("group", groupId)
			.setParameter("by", by)
			.setParameter("now", now)
			.executeUpdate();
	}

	/** 지금 고른 것(picked = 1) 모두. 폐기된 세팅과 필수로 돌린 세팅의 기록은 뺀다. */
	public List<SettingPickDto> picks(String project) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT p.item_id, p.person FROM setting_picks p JOIN (" + LIVE_OPTIONAL
					+ ") o ON o.item_id = p.item_id WHERE p.project = :project AND p.picked = 1 ORDER BY p.item_id, p.person")
			.setParameter("project", project)
			.getResultList();
		List<SettingPickDto> found = new ArrayList<>();
		for (Object row : rows) {
			Object[] cells = (Object[]) row;
			found.add(new SettingPickDto(number(cells[0]), (String) cells[1]));
		}
		return found;
	}

	/** 한 사람이 지금 고른 선택 세팅의 번호. 폐기된 세팅과 필수로 돌린 세팅은 뺀다. */
	public Set<Long> picksOf(String project, String person) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT p.item_id FROM setting_picks p JOIN (" + LIVE_OPTIONAL + ") o ON o.item_id = p.item_id "
					+ "WHERE p.project = :project AND p.person = :person AND p.picked = 1")
			.setParameter("project", project)
			.setParameter("person", person)
			.getResultList();
		Set<Long> found = new HashSet<>();
		for (Object row : rows) {
			found.add(number(row));
		}
		return found;
	}

	/** 한 묶음에서 지금 고른 기록. 최근에 고른 것부터. 폐기된 세팅은 뺀다. */
	public List<SettingPickDto> picksInGroup(String project, long groupId) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT p.item_id, p.person FROM setting_picks p "
					+ "JOIN setting_options o ON o.item_id = p.item_id AND o.project = p.project "
					+ "JOIN items i ON i.id = o.item_id AND i.project = o.project "
					+ "WHERE p.project = :project AND o.group_id = :group AND o.mode = '" + SettingRules.OPTIONAL
					+ "' AND i.status = '" + ItemStatus.VALID + "' AND i.approved_by IS NOT NULL AND p.picked = 1 "
					+ "ORDER BY p.updated_at DESC, p.item_id DESC")
			.setParameter("project", project)
			.setParameter("group", groupId)
			.getResultList();
		List<SettingPickDto> found = new ArrayList<>();
		for (Object row : rows) {
			Object[] cells = (Object[]) row;
			found.add(new SettingPickDto(number(cells[0]), (String) cells[1]));
		}
		return found;
	}

	/** 지금 그 세팅을 고른 사람들. */
	public List<String> pickersOf(String project, long itemId) {
		List<?> rows = this.entities
			.createNativeQuery("SELECT person FROM setting_picks WHERE project = :project AND item_id = :item AND picked = 1 "
					+ "ORDER BY person")
			.setParameter("project", project)
			.setParameter("item", itemId)
			.getResultList();
		return rows.stream().map(String.class::cast).toList();
	}

	public void setPick(String project, long itemId, String person, boolean picked, String via, long now) {
		this.entities
			.createNativeQuery("INSERT INTO setting_picks(item_id, project, person, picked, updated_via, updated_at) "
					+ "VALUES (:item, :project, :person, :picked, :via, :now) AS fresh "
					+ "ON DUPLICATE KEY UPDATE picked = fresh.picked, updated_via = fresh.updated_via, "
					+ "updated_at = fresh.updated_at")
			.setParameter("item", itemId)
			.setParameter("project", project)
			.setParameter("person", person)
			.setParameter("picked", picked ? 1 : 0)
			.setParameter("via", via)
			.setParameter("now", now)
			.executeUpdate();
	}

	private static long number(Object value) {
		if (value instanceof Boolean flag) {
			return flag ? 1 : 0;
		}
		if (value instanceof BigInteger big) {
			return big.longValue();
		}
		return ((Number) value).longValue();
	}

}
