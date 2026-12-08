package garlic.login.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "user_google_accounts")
public class UserGoogleAccountEntity {

	@Id
	@Column(name = "user_id")
	private Long userId;

	@Column(name = "google_sub", nullable = false)
	private String googleSub;

	@Column(name = "created_at", nullable = false)
	private long createdAt;

	protected UserGoogleAccountEntity() {
	}

	public UserGoogleAccountEntity(long userId, String googleSub, long now) {
		this.userId = userId;
		this.googleSub = googleSub;
		this.createdAt = now;
	}

}
