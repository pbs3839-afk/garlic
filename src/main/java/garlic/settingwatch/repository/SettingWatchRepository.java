package garlic.settingwatch.repository;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.EntityManager;

import garlic.item.entity.ItemStatus;
import garlic.settingwatch.dto.VersionNotice;
import garlic.settingwatch.entity.SettingWatchEntity;
import garlic.settingwatch.service.ApprovedSetting;
import garlic.settingwatch.service.DueWatch;
import garlic.settingwatch.service.ReleaseVersion;
import garlic.settingwatch.service.WatchOutcome;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class SettingWatchRepository {

	private static final String APPROVED = "SELECT i.id, i.project, i.body FROM items i "
			+ "JOIN kinds k ON k.project = i.project AND k.`key` = i.kind "
			+ "JOIN projects p ON p.`key` = i.project AND p.closed_at IS NULL "
			+ "WHERE i.status = '" + ItemStatus.VALID + "' AND i.approved_by IS NOT NULL AND k.is_setting = 1";

	private static final String NEWER = "SELECT w.item_id, w.pinned, w.latest, w.notes_url FROM setting_watches w "
			+ "JOIN items i ON i.id = w.item_id AND i.project = w.project "
			+ "JOIN kinds k ON k.project = i.project AND k.`key` = i.kind "
			+ "WHERE w.project = :project AND w.outcome = '" + WatchOutcome.NEWER + "' AND i.status = '" + ItemStatus.VALID
			+ "' AND i.approved_by IS NOT NULL "
			+ "AND k.is_setting = 1";

	private static final String ROLE = " AND EXISTS (SELECT 1 FROM item_roles r JOIN roles o ON o.project = r.project "
			+ "AND o.`key` = r.role WHERE r.item_id = i.id AND (r.role = :role OR o.for_all = 1))";

	/** 필수 세팅이거나 그 사람이 고른 선택 세팅만 남긴다(0032). */
	private static final String USED_BY = " AND (NOT EXISTS (SELECT 1 FROM setting_options so WHERE so.item_id = i.id "
			+ "AND so.mode = 'optional') OR EXISTS (SELECT 1 FROM setting_picks sp WHERE sp.item_id = i.id "
			+ "AND sp.person = :person AND sp.picked = 1))";

	private final EntityManager entities;

	SettingWatchRepository(EntityManager entities) {
		this.entities = entities;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<ApprovedSetting> approvedSettings() {
		List<Object[]> rows = this.entities.createNativeQuery(APPROVED).getResultList();
		List<ApprovedSetting> found = new ArrayList<>();
		for (Object[] row : rows) {
			found.add(new ApprovedSetting(((Number) row[0]).longValue(), (String) row[1], (String) row[2]));
		}
		return found;
	}

	@Transactional(readOnly = true)
	public List<Long> ids() {
		return this.entities.createQuery("SELECT w.itemId FROM SettingWatchEntity w", Long.class).getResultList();
	}

	@Transactional
	public void upsert(long itemId, String project, String owner, String repo, String pinned) {
		SettingWatchEntity row = this.entities.find(SettingWatchEntity.class, itemId);
		if (row == null) {
			this.entities.persist(new SettingWatchEntity(itemId, project, owner, repo, pinned));
			return;
		}
		if (row.samePin(owner, repo, pinned) && !WatchOutcome.IGNORED.equals(row.outcome())) {
			return;
		}
		row.resetPin(owner, repo, pinned);
	}

	@Transactional
	public void ignore(long itemId) {
		SettingWatchEntity row = this.entities.find(SettingWatchEntity.class, itemId);
		if (row != null && !WatchOutcome.IGNORED.equals(row.outcome())) {
			row.ignore();
		}
	}

	@Transactional(readOnly = true)
	public List<DueWatch> due(long before) {
		List<SettingWatchEntity> rows = this.entities
			.createQuery("SELECT w FROM SettingWatchEntity w WHERE w.outcome <> :ignored "
					+ "AND (w.checkedAt IS NULL OR w.checkedAt <= :before) ORDER BY w.itemId", SettingWatchEntity.class)
			.setParameter("ignored", WatchOutcome.IGNORED)
			.setParameter("before", before)
			.getResultList();
		List<DueWatch> due = new ArrayList<>();
		for (SettingWatchEntity row : rows) {
			due.add(new DueWatch(row.itemId(), row.owner(), row.repo(), row.pinned()));
		}
		return due;
	}

	@Transactional
	public void record(long itemId, String latest, String notesUrl, String outcome, long checkedAt, String detail) {
		SettingWatchEntity row = this.entities.find(SettingWatchEntity.class, itemId);
		if (row == null || WatchOutcome.IGNORED.equals(row.outcome())) {
			return;
		}
		row.checked(latest, blank(notesUrl), outcome, checkedAt, blank(detail));
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<VersionNotice> newer(String project, String role, String person) {
		String sql = NEWER + (role == null ? "" : ROLE) + USED_BY + " ORDER BY w.item_id";
		var query = this.entities.createNativeQuery(sql).setParameter("project", project).setParameter("person", person);
		if (role != null) {
			query.setParameter("role", role);
		}
		return notices(query.getResultList());
	}

	@SuppressWarnings("unchecked")
	private static List<VersionNotice> notices(List<?> rows) {
		List<VersionNotice> found = new ArrayList<>();
		for (Object row : rows) {
			Object[] cells = (Object[]) row;
			found.add(new VersionNotice(((Number) cells[0]).longValue(), ReleaseVersion.display((String) cells[1]),
					ReleaseVersion.display((String) cells[2]), (String) cells[3]));
		}
		return found;
	}

	private static String blank(String value) {
		return value == null || value.isBlank() ? null : value;
	}

}
