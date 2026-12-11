package garlic.worklog.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "work_log_items")
@IdClass(WorkLogItemEntity.Key.class)
public class WorkLogItemEntity {

	public static class Key implements Serializable {

		private Long logId;

		private Long itemId;

		@Override
		public boolean equals(Object other) {
			return other instanceof Key key && java.util.Objects.equals(this.logId, key.logId)
					&& java.util.Objects.equals(this.itemId, key.itemId);
		}

		@Override
		public int hashCode() {
			return java.util.Objects.hash(this.logId, this.itemId);
		}

	}

	@Id
	@Column(name = "log_id")
	private Long logId;

	@Id
	@Column(name = "item_id")
	private Long itemId;

	@Column(nullable = false)
	private String project;

	/** 이 작업에서 사람이나 리뷰가 이 규칙을 어겼다고 지적했는지. 아니면 근거로 쓴 항목이다. */
	@Column(nullable = false)
	private boolean slip;

	protected WorkLogItemEntity() {
	}

	public WorkLogItemEntity(long logId, long itemId, String project, boolean slip) {
		this.logId = logId;
		this.itemId = itemId;
		this.project = project;
		this.slip = slip;
	}

}
