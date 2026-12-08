package garlic.claim.entity;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "work_claim_areas")
@IdClass(ClaimAreaEntity.Key.class)
public class ClaimAreaEntity {

	public static class Key implements Serializable {

		private Long claimId;

		private String path;

		@Override
		public boolean equals(Object other) {
			return other instanceof Key key && Objects.equals(this.claimId, key.claimId) && Objects.equals(this.path, key.path);
		}

		@Override
		public int hashCode() {
			return Objects.hash(this.claimId, this.path);
		}

	}

	@Id
	@Column(name = "claim_id")
	private Long claimId;

	@Id
	private String path;

	protected ClaimAreaEntity() {
	}

	public ClaimAreaEntity(long claimId, String path) {
		this.claimId = claimId;
		this.path = path;
	}

}
