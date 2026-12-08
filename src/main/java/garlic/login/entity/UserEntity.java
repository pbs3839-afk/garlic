package garlic.login.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import garlic.login.dto.UserDto;

@Entity
@Table(name = "users")
public class UserEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column
	private String email;

	@Column(nullable = false)
	private String name;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	protected UserEntity() {
	}

	public UserEntity(String email, String name, long now) {
		this.email = email;
		this.name = name;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public UserDto toUser() {
		return new UserDto(this.id, this.email, this.name);
	}

	public Long id() {
		return this.id;
	}

}
