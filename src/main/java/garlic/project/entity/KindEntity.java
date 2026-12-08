package garlic.project.entity;

import garlic.project.dto.KindDto;
import garlic.project.dto.KindRuleDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

@Entity
@Table(name = "kinds")
@IdClass(SettingKey.class)
public class KindEntity {

	@Id
	@Column(updatable = false)
	private String project;

	@Id
	@Column(name = "`key`", updatable = false)
	private String code;

	@Column(nullable = false)
	private String label;

	@Column(name = "needs_approval", nullable = false)
	private boolean needsApproval;

	@Column(name = "needs_reason", nullable = false)
	private boolean needsReason;

	@Column(name = "is_setting", nullable = false)
	private boolean setting;

	@Column(nullable = false)
	private boolean active;

	@Column(name = "updated_by", nullable = false)
	private String updatedBy;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	protected KindEntity() {
	}

	public KindEntity(String project, KindDto kind, String by, long now) {
		this.project = project;
		this.code = kind.key();
		this.label = kind.label();
		this.needsApproval = kind.needsApproval();
		this.needsReason = kind.needsReason();
		this.setting = false;
		this.active = kind.active();
		this.updatedBy = by;
		this.updatedAt = now;
	}

	public String code() {
		return this.code;
	}

	public String label() {
		return this.label;
	}

	public KindDto toKind() {
		return new KindDto(this.code, this.label, this.needsApproval, this.needsReason, this.active);
	}

	public KindRuleDto toKindRule() {
		return new KindRuleDto(this.code, this.label, this.needsApproval, this.needsReason);
	}

}
