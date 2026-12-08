package garlic.login.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import garlic.login.dto.SpaceDto;

@Entity
@Table(name = "spaces")
public class SpaceEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String kind;

	@Column(nullable = false)
	private String name;

	@Column(name = "owner_user_id", updatable = false)
	private Long ownerUserId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	protected SpaceEntity() {
	}

	public static SpaceEntity personal(long ownerUserId, String name, long now) {
		SpaceEntity space = new SpaceEntity();
		space.kind = "personal";
		space.name = name;
		space.ownerUserId = ownerUserId;
		space.createdAt = now;
		return space;
	}

	public SpaceDto toSpace() {
		return new SpaceDto(this.id, this.kind, this.name);
	}

	public Long id() {
		return this.id;
	}

}
