package garlic.settingwatch.entity;

import garlic.settingwatch.service.WatchOutcome;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "setting_watches")
public class SettingWatchEntity {

	@Id
	@Column(name = "item_id", nullable = false, updatable = false)
	private Long itemId;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false)
	private String owner;

	@Column(nullable = false)
	private String repo;

	@Column(nullable = false)
	private String pinned;

	private String latest;

	@Column(name = "notes_url")
	private String notesUrl;

	@Column(nullable = false)
	private String outcome;

	@Column(name = "checked_at")
	private Long checkedAt;

	private String detail;

	protected SettingWatchEntity() {
	}

	public SettingWatchEntity(long itemId, String project, String owner, String repo, String pinned) {
		this.itemId = itemId;
		this.project = project;
		this.owner = owner;
		this.repo = repo;
		this.pinned = pinned;
		this.outcome = WatchOutcome.PENDING;
	}

	public long itemId() {
		return this.itemId;
	}

	public String owner() {
		return this.owner;
	}

	public String repo() {
		return this.repo;
	}

	public String pinned() {
		return this.pinned;
	}

	public String outcome() {
		return this.outcome;
	}

	public boolean samePin(String owner, String repo, String pinned) {
		return this.owner.equals(owner) && this.repo.equals(repo) && this.pinned.equals(pinned);
	}

	public void resetPin(String owner, String repo, String pinned) {
		this.owner = owner;
		this.repo = repo;
		this.pinned = pinned;
		this.latest = null;
		this.notesUrl = null;
		this.outcome = WatchOutcome.PENDING;
		this.checkedAt = null;
		this.detail = null;
	}

	public void ignore() {
		this.outcome = WatchOutcome.IGNORED;
	}

	public void checked(String latest, String notesUrl, String outcome, long checkedAt, String detail) {
		this.latest = latest;
		this.notesUrl = notesUrl;
		this.outcome = outcome;
		this.checkedAt = checkedAt;
		this.detail = detail;
	}

}
