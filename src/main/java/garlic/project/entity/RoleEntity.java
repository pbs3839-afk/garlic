package garlic.project.entity;

import garlic.project.dto.RoleDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

@Entity
@Table(name = "roles")
@IdClass(SettingKey.class)
public class RoleEntity {

	@Id
	@Column(updatable = false)
	private String project;

	@Id
	@Column(name = "`key`", updatable = false)
	private String code;

	@Column(nullable = false)
	private String label;

	@Column(nullable = false)
	private boolean active;

	@Column(name = "for_all", nullable = false)
	private boolean forAll;

	@Column(name = "suggest_skills", nullable = false)
	private boolean suggestSkills;

	@Column(name = "updated_by", nullable = false)
	private String updatedBy;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	protected RoleEntity() {
	}

	public RoleEntity(String project, RoleDto role, String by, long now) {
		this.project = project;
		this.code = role.key();
		this.label = role.label();
		this.active = role.active();
		this.forAll = role.forAll();
		this.suggestSkills = role.suggestSkills();
		this.updatedBy = by;
		this.updatedAt = now;
	}

	public String code() {
		return this.code;
	}

	public String label() {
		return this.label;
	}

	public RoleDto toRole() {
		return new RoleDto(this.code, this.label, this.forAll, this.active, this.suggestSkills);
	}

}
