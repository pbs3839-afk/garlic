package garlic.item.entity;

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
@Table(name = "item_roles")
@IdClass(ItemRoleEntity.Key.class)
public class ItemRoleEntity {

	public static class Key implements Serializable {

		private Long itemId;

		private String role;

		@Override
		public boolean equals(Object other) {
			return other instanceof Key key && Objects.equals(this.itemId, key.itemId) && Objects.equals(this.role, key.role);
		}

		@Override
		public int hashCode() {
			return Objects.hash(this.itemId, this.role);
		}

	}

	@Id
	@Column(name = "item_id")
	private Long itemId;

	@Id
	private String role;

	@Column(nullable = false)
	private String project;

	protected ItemRoleEntity() {
	}

	public ItemRoleEntity(long itemId, String project, String role) {
		this.itemId = itemId;
		this.project = project;
		this.role = role;
	}

	public long itemId() {
		return this.itemId;
	}

	public String role() {
		return this.role;
	}

}
