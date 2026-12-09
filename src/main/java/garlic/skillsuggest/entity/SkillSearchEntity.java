package garlic.skillsuggest.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** find_skills가 GitHub로 보낸 검색어 한 번. 쓰고 끝난다. */
@Entity
@Table(name = "skill_searches")
public class SkillSearchEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false, updatable = false)
	private String role;

	@Column(nullable = false, updatable = false)
	private String person;

	@Column(nullable = false, updatable = false)
	private String words;

	@Column(nullable = false, updatable = false)
	private int found;

	@Column(name = "searched_at", nullable = false, updatable = false)
	private long searchedAt;

	protected SkillSearchEntity() {
	}

	public SkillSearchEntity(String project, String role, String person, String words, int found, long searchedAt) {
		this.project = project;
		this.role = role;
		this.person = person;
		this.words = words;
		this.found = found;
		this.searchedAt = searchedAt;
	}

}
