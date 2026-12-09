package garlic.skillsuggest.service;

import static org.assertj.core.api.Assertions.assertThat;

import garlic.skillsuggest.dto.SkillSource;
import org.junit.jupiter.api.Test;

class SkillTextTest {

	@Test
	void 머리말의_한_줄_여러_줄_따옴표_값을_읽는다() {
		String text = """
				---
				name: 'pdf'
				description: >
				  PDF를 읽고
				  나눠요: 쪽마다
				metadata:
				  owner: someone
				---
				name: 본문의 것은 읽지 않는다
				""";
		assertThat(SkillSuggestService.frontmatter(text)).containsEntry("name", "pdf")
			.containsEntry("description", "PDF를 읽고 나눠요: 쪽마다")
			.doesNotContainKey("owner");
		assertThat(SkillSuggestService.frontmatter("머리말 없음\nname: x")).isEmpty();
	}

	@Test
	void 바깥_글은_한_줄로_다듬어_자른다() {
		assertThat(SkillSuggestService.clean("a\u0000b\n\n<script>`x`", 100)).isEqualTo("a b script x");
		assertThat(SkillSuggestService.clean("가".repeat(300), 200)).hasSize(200).endsWith("…");
		assertThat(SkillSuggestService.clean(null, 10)).isEmpty();
	}

	@Test
	void 스킬_출처는_GitHub_이름과_SKILL_md로_끝나는_경로만_받는다() {
		assertThat(SkillSource.parse("acme/skills", "a/b/SKILL.md")).isPresent();
		assertThat(SkillSource.parse("acme/skills", "SKILL.md")).isPresent();
		assertThat(SkillSource.parse("acme/skills", "../SKILL.md")).isEmpty();
		assertThat(SkillSource.parse("acme/skills", "a//SKILL.md")).isEmpty();
		assertThat(SkillSource.parse("acme/skills", "README.md")).isEmpty();
		assertThat(SkillSource.parse("acme", "SKILL.md")).isEmpty();
		assertThat(SkillSource.parse("acme/skills/x", "SKILL.md")).isEmpty();
		assertThat(SkillSource.parse("ac me/skills", "SKILL.md")).isEmpty();
		assertThat(SkillSource.parse("acme/skills", "a b/SKILL.md")).isEmpty();
		SkillSource source = SkillSource.parse("Acme/Skills", "x/SKILL.md").orElseThrow();
		assertThat(source.url("abc")).as("GitHub는 owner/repo의 대소문자를 가리지 않아 소문자로 둔다")
			.isEqualTo("https://github.com/acme/skills/blob/abc/x/SKILL.md");
		assertThat(source.mentionedIn("출처: https://github.com/Acme/Skills/blob/v1/x/SKILL.md")).isTrue();
		assertThat(source.mentionedIn("출처: https://github.com/acme/skills/tree/main/x 를 써요")).isTrue();
		assertThat(source.mentionedIn("https://raw.githubusercontent.com/acme/skills/v1/x/SKILL.md")).isTrue();
		assertThat(source.mentionedIn("출처: https://github.com/acme/skills-old/blob/v1/x/SKILL.md")).isFalse();
		assertThat(source.mentionedIn("https://github.com/acme/skills/blob/v1/y/x/SKILL.md")).as("경로는 통째로 같아야 한다")
			.isFalse();
		assertThat(source.mentionedIn("https://github.com/acme/skills/blob/v1/x2/SKILL.md 와 x/SKILL.md")).isFalse();
		SkillSource root = SkillSource.parse("acme/skills", "SKILL.md").orElseThrow();
		assertThat(root.mentionedIn("저장소: https://github.com/acme/skills.")).isTrue();
		assertThat(root.mentionedIn("https://github.com/acme/skills/blob/main/SKILL.md")).isTrue();
		assertThat(root.mentionedIn("https://github.com/acme/skills/blob/main/x/SKILL.md")).isFalse();
		assertThat(root.mentionedIn("https://github.com/acme/skills/releases")).isFalse();
		assertThat(root.mentionedIn("https://github.com/acme/skills.js")).isFalse();
	}

}
