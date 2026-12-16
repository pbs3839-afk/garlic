package garlic.skillsuggest.entity;

import garlic.skillsuggest.dto.RecommendationView;
import garlic.skillsuggest.dto.RepoInfo;
import garlic.skillsuggest.dto.SkillSource;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** recommend_setting이 올린 AI 세팅 항목 하나의 출처와 근거. 쓰고 끝난다. */
@Entity
@Table(name = "setting_recommendations")
public class SettingRecommendationEntity {

	@Id
	@Column(name = "item_id", nullable = false, updatable = false)
	private Long itemId;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false, updatable = false)
	private String role;

	@Column(nullable = false, updatable = false)
	private String person;

	@Column(nullable = false, updatable = false)
	private String tool;

	@Column(nullable = false, updatable = false)
	private String owner;

	@Column(nullable = false, updatable = false)
	private String repo;

	@Column(nullable = false, updatable = false)
	private String path;

	@Column(name = "commit_sha", nullable = false, updatable = false)
	private String commitSha;

	@Column(nullable = false, updatable = false)
	private int stars;

	@Column(name = "pushed_at", nullable = false, updatable = false)
	private long pushedAt;

	@Column(nullable = false, updatable = false)
	private String license;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	protected SettingRecommendationEntity() {
	}

	public SettingRecommendationEntity(long itemId, String project, String role, String person, String tool,
			SkillSource source, String commitSha, RepoInfo repo, long createdAt) {
		this.itemId = itemId;
		this.project = project;
		this.role = role;
		this.person = person;
		this.tool = tool;
		this.owner = source.owner();
		this.repo = source.repo();
		this.path = source.path();
		this.commitSha = commitSha;
		this.stars = repo.stars();
		this.pushedAt = repo.pushedAt();
		this.license = repo.license();
		this.createdAt = createdAt;
	}

	public long itemId() {
		return this.itemId;
	}

	public String project() {
		return this.project;
	}

	public RecommendationView toView() {
		SkillSource source = new SkillSource(this.owner, this.repo, this.path);
		return new RecommendationView(this.role, this.tool, source.fullName(), this.path, source.url(this.commitSha),
				this.commitSha, this.stars, this.pushedAt, this.license);
	}

}
