package garlic.member.entity;

import garlic.member.dto.SeatDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "project_people")
public class SeatEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(name = "user_id", nullable = false, updatable = false)
	private long userId;

	@Column(nullable = false, updatable = false)
	private String name;

	@Column(nullable = false)
	private String role;

	@Column(nullable = false)
	private String status;

	@Column(name = "created_by", nullable = false, updatable = false)
	private String createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "updated_by", nullable = false)
	private String updatedBy;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	protected SeatEntity() {
	}

	public SeatEntity(String project, long userId, String name, String role, String by, long now) {
		this.project = project;
		this.userId = userId;
		this.name = name;
		this.role = role;
		this.status = "active";
		this.createdBy = by;
		this.createdAt = now;
		this.updatedBy = by;
		this.updatedAt = now;
	}

	public long id() {
		return this.id;
	}

	public SeatDto toSeat() {
		return new SeatDto(this.id, this.project, this.userId, this.name, this.role, this.status, this.createdAt);
	}

}
