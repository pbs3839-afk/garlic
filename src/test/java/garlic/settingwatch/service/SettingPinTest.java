package garlic.settingwatch.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SettingPinTest {

	@Test
	void 출처와_버전_줄을_핀으로_읽는다() {
		SettingPin pin = SettingPin.parse("출처: https://github.com/acme/skill\n버전: 0.6.15").orElseThrow();

		assertThat(pin.owner()).isEqualTo("acme");
		assertThat(pin.repo()).isEqualTo("skill");
		assertThat(pin.pinnedRaw()).isEqualTo("0.6.15");
	}

	@Test
	void 영문_버전과_git_주소도_읽는다() {
		SettingPin pin = SettingPin.parse("version: v1.2.3\nhttps://github.com/acme/skill.git").orElseThrow();

		assertThat(pin.repo()).isEqualTo("skill");
		assertThat(pin.pinnedRaw()).isEqualTo("v1.2.3");
		assertThat(pin.version()).isEqualTo(ReleaseVersion.parse("1.2.3").orElseThrow());
	}

	@Test
	void 릴리스_태그_주소만_있어도_그_태그를_핀으로_쓴다() {
		SettingPin pin = SettingPin.parse("https://github.com/acme/skill/releases/tag/v0.4.1").orElseThrow();

		assertThat(pin.pinnedRaw()).isEqualTo("v0.4.1");
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"출처: `https://github.com/acme/skill`\n버전: 1.2.3",
			"출처: **https://github.com/acme/skill**\n버전: 1.2.3",
			"https://github.com/acme/skill에서 받는다.\n버전: 1.2.3",
			"https://github.com/acme/skill: 리뷰 스킬\n버전: 1.2.3",
			"https://github.com/acme/skill\n**버전**: 1.2.3",
			"https://github.com/acme/skill\n**버전:** 1.2.3",
			"https://github.com/acme/skill\n버전: `1.2.3`",
			"https://github.com/acme/skill/releases/tag/1.2.3로 고정한다",
			"[skill](https://github.com/acme/skill)\n버전: 1.2.3",
			"https://github.com/Acme/Skill\nhttps://github.com/acme/skill\n버전: 1.2.3" })
	void 마크다운이나_조사가_붙어도_읽는다(String body) {
		SettingPin pin = SettingPin.parse(body).orElseThrow();

		assertThat(pin.owner() + "/" + pin.repo()).isEqualTo("acme/skill");
		assertThat(pin.pinnedRaw()).isEqualTo("1.2.3");
	}

	@Test
	void 태그가_서로_다르면_비운다() {
		assertThat(SettingPin.parse("https://github.com/acme/skill/releases/tag/v0.4.1\n"
				+ "https://github.com/acme/skill/releases/tag/v0.5.0")).isEmpty();
	}

	@Test
	void 같은_저장소가_두_번_나와도_핀_하나다() {
		SettingPin pin = SettingPin.parse("https://github.com/acme/skill\nhttps://github.com/acme/skill/tree/main\n버전: 1").orElseThrow();

		assertThat(pin.pinnedRaw()).isEqualTo("1");
	}

	@Test
	void 저장소가_둘이면_비운다() {
		assertThat(SettingPin.parse("https://github.com/acme/skill\nhttps://github.com/acme/other\n버전: 1.0.0")).isEmpty();
	}

	@Test
	void 깃허브가_아니면_비운다() {
		assertThat(SettingPin.parse("출처: https://example.com/acme/skill\n버전: 1.0.0")).isEmpty();
	}

	@Test
	void 버전이_숫자가_아니면_비운다() {
		assertThat(SettingPin.parse("출처: https://github.com/acme/skill\n버전: 저장소의 main")).isEmpty();
	}

	@Test
	void 버전이_64자를_넘으면_비운다() {
		assertThat(SettingPin.parse("https://github.com/acme/skill\n버전: 1.0.0-" + "a".repeat(60))).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/skill/releases/tag/v1.0.0-" + "a".repeat(60))).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/skill\n버전: 1.0.0-" + "a".repeat(58))).isPresent();
	}

	@Test
	void 퍼센트가_든_태그_주소도_예외_없이_읽는다() {
		assertThat(SettingPin.parse("https://github.com/acme/skill/releases/tag/v1%25zz")).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/skill/releases/tag/v1%25")).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/skill/releases/tag/v1.2%2B3").orElseThrow().pinnedRaw()).isEqualTo("v1.2+3");
	}

	@Test
	void 문장_끝_마침표와_프리릴리스_뒤_빌드도_버전으로_읽는다() {
		assertThat(SettingPin.parse("https://github.com/acme/skill\n버전: 0.6.15.").orElseThrow().pinnedRaw()).isEqualTo("0.6.15");
		assertThat(SettingPin.parse("https://github.com/acme/skill\nversion: 1.0.0-rc.1+build").orElseThrow().pinnedRaw())
			.isEqualTo("1.0.0-rc.1+build");
	}

	@Test
	void 점만으로_된_이름은_저장소로_보지_않는다() {
		assertThat(SettingPin.parse("https://github.com/../user\n버전: 1.0.0")).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/..\n버전: 1.0.0")).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/./releases/tag/v1.0.0")).isEmpty();
		assertThat(SettingPin.parse("https://github.com/acme/.github\n버전: 1.0.0")).isPresent();
	}

	@Test
	void 버전_줄이_서로_다르면_비우고_같으면_쓴다() {
		assertThat(SettingPin.parse("Node version: 20\nhttps://github.com/acme/skill\n버전: 0.6.15")).isEmpty();
		assertThat(SettingPin.parse("버전: 0.6.15\nhttps://github.com/acme/skill\nversion: v0.6.15").orElseThrow().pinnedRaw())
			.isEqualTo("0.6.15");
	}

	@Test
	void 프리릴리스는_점으로_나눠_숫자는_숫자로_비교한다() {
		assertThat(ReleaseVersion.parse("1.0.0-beta.2").orElseThrow()).isLessThan(ReleaseVersion.parse("1.0.0-beta.10").orElseThrow());
		assertThat(ReleaseVersion.parse("1.0.0-alpha").orElseThrow()).isLessThan(ReleaseVersion.parse("1.0.0-alpha.1").orElseThrow());
		assertThat(ReleaseVersion.parse("1.0.0-1").orElseThrow()).isLessThan(ReleaseVersion.parse("1.0.0-alpha").orElseThrow());
		assertThat(ReleaseVersion.parse("1.0.0-alpha.beta").orElseThrow()).isLessThan(ReleaseVersion.parse("1.0.0-beta").orElseThrow());
		assertThat(ReleaseVersion.parse("1.0.0-rc.1").orElseThrow()).isLessThan(ReleaseVersion.parse("1.0.0").orElseThrow());
	}

	@Test
	void 버전을_숫자로_비교한다() {
		ReleaseVersion older = ReleaseVersion.parse("0.6.15").orElseThrow();
		ReleaseVersion newer = ReleaseVersion.parse("0.7.0").orElseThrow();
		assertThat(older).isLessThan(newer);
		assertThat(ReleaseVersion.parse("v1.2.3")).contains(ReleaseVersion.parse("1.2.3").orElseThrow());
		assertThat(ReleaseVersion.parse("1.2.3-beta").orElseThrow()).isLessThan(ReleaseVersion.parse("1.2.3").orElseThrow());
		assertThat(ReleaseVersion.parse("1.9").orElseThrow()).isLessThan(ReleaseVersion.parse("1.10").orElseThrow());
		assertThat(ReleaseVersion.parse("1.2").orElseThrow().compareTo(ReleaseVersion.parse("1.2.0").orElseThrow())).isZero();
		assertThat(ReleaseVersion.display("v0.7.0")).isEqualTo("0.7.0");
		assertThat(ReleaseVersion.display("0.6.15")).isEqualTo("0.6.15");
	}

}
