package garlic.item.entity;

import garlic.item.dto.ItemChangeDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "item_history")
public class ItemHistoryEntity {

	@Id
	private Long id;

	@Column(name = "item_id", nullable = false)
	private long itemId;

	@Column(name = "`change`", nullable = false)
	private String change;

	@Column(name = "changed_by", nullable = false)
	private String changedBy;

	@Column(nullable = false)
	private String via;

	@Column(name = "changed_at", nullable = false)
	private long changedAt;

	protected ItemHistoryEntity() {
	}

	public ItemChangeDto toChange() {
		return new ItemChangeDto(this.change, this.changedBy, this.via, this.changedAt);
	}

}
