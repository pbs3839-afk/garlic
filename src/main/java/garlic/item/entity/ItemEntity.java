package garlic.item.entity;

import java.util.List;

import garlic.item.dto.GuardDto;
import garlic.item.dto.ItemDto;
import garlic.item.dto.ItemLineDto;
import garlic.item.dto.ItemRowDto;
import garlic.item.dto.ItemTextDto;
import garlic.item.dto.NewItemDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "items")
public class ItemEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false)
	private String title;

	@Column(nullable = false, updatable = false)
	private String kind;

	@Column(nullable = false)
	private String status;

	@Column(nullable = false)
	private String summary;

	@Column(nullable = false)
	private String body;

	private String reason;

	@Column(nullable = false, updatable = false)
	private String author;

	@Column(nullable = false, updatable = false)
	private String via;

	@Column(name = "approved_by")
	private String approvedBy;

	@Column(name = "approved_at")
	private Long approvedAt;

	@Column(updatable = false)
	private Long replaces;

	@Column(name = "replaced_by")
	private Long replacedBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	@Column(name = "updated_by", nullable = false)
	private String updatedBy;

	@Column(name = "updated_via", nullable = false)
	private String updatedVia;

	@Column(name = "guard_kind")
	private String guardKind;

	@Column(name = "guard_check")
	private String guardCheck;

	protected ItemEntity() {
	}

	public ItemEntity(NewItemDto item, String via) {
		this.project = item.project();
		this.title = item.title();
		this.kind = item.kind();
		this.status = item.status();
		this.summary = item.summary();
		this.body = (item.body() != null) ? item.body() : "";
		this.reason = item.reason();
		this.author = item.author();
		this.via = via;
		this.replaces = item.replaces();
		this.createdAt = item.now();
		this.updatedAt = item.now();
		this.updatedBy = item.author();
		this.updatedVia = via;
		if (item.guard() != null) {
			this.guardKind = item.guard().kind();
			this.guardCheck = item.guard().check();
		}
	}

	public long id() {
		return this.id;
	}

	public ItemDto toItem(List<String> roles) {
		return new ItemDto(this.id, this.project, this.title, this.kind, this.status, this.summary, this.body,
				this.reason, this.author, this.via, this.approvedBy, this.approvedAt, this.replaces, this.replacedBy,
				this.createdAt, this.updatedAt, roles, guard());
	}

	private GuardDto guard() {
		return (this.guardKind == null) ? null : new GuardDto(this.guardKind, this.guardCheck);
	}

	public ItemLineDto toLine() {
		return new ItemLineDto(this.id, this.kind, this.status, this.title, this.summary);
	}

	/** 검색 서버에 보낼 한 줄과 본문. */
	public ItemTextDto toText() {
		return new ItemTextDto(toLine(), this.body);
	}

	public ItemRowDto toRow(List<String> roles) {
		return new ItemRowDto(this.id, this.kind, this.status, this.title, this.summary, roles, this.author,
				this.via, this.approvedBy, this.createdAt, this.updatedAt, this.replaces, this.replacedBy, guard());
	}

}
