package garlic.claim.service;

import garlic.common.Rejection;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class ClaimPathRulesTest {

	private static final long HOUR = ClaimRules.HOUR;

	@Test
	void 영역은_빈칸을_떼고_빈_것과_겹치는_것을_뺀다() {
		assertThat(ClaimRules.areas(Arrays.asList(" src/server/auth ", "", null, "src/server/auth", "web/src/login"),
				"areas"))
			.containsExactly("src/server/auth", "web/src/login");
	}

	@Test
	void 영역은_유니코드_NFC로_맞춘다() {
		String decomposed = Normalizer.normalize("docs/설계", Normalizer.Form.NFD);
		assertThat(ClaimRules.areas(List.of(decomposed, "docs/설계"), "areas")).containsExactly("docs/설계");
		assertThat(ClaimRules.normalize(decomposed)).isEqualTo("docs/설계");
	}

	@Test
	void 어긋난_경로는_이유와_고치는_방법을_같이_준다() {
		assertThatThrownBy(() -> ClaimRules.areas(List.of("src/*"), "areas")).isInstanceOf(Rejection.class)
			.hasMessageStartingWith("거절: *가 든 경로는 받지 않아요(src/*).")
			.hasMessageContaining("areas에 폴더나 파일 하나를 가리키는 경로를 적어 주세요");
		for (String path : List.of("/src/a", "src/a/", "src//a", "src/./a", "src/../a", "..", ".", "src\\a")) {
			assertThatThrownBy(() -> ClaimRules.checkPath(path, "path")).as(path).isInstanceOf(Rejection.class);
		}
		for (String path : List.of("src/a.b/c.ts", ".github/workflows/test.yml", "src/..hidden/a", "README.md")) {
			ClaimRules.checkPath(path, "path");
		}
	}

	@Test
	void 최상위_경로는_영역으로_잡지_못한다() {
		assertThatThrownBy(() -> ClaimRules.checkDepth("src", "areas")).isInstanceOf(Rejection.class)
			.hasMessageContaining("영역이 너무 넓어요(src)");
		ClaimRules.checkDepth("src/server", "areas");
	}

	@Test
	void 유지_시간은_비우면_1시간이고_1에서_24까지_받는다() {
		assertThat(ClaimRules.hours(null, "hours")).isEqualTo(1);
		assertThat(ClaimRules.hours(1, "hours")).isEqualTo(1);
		assertThat(ClaimRules.hours(24, "hours")).isEqualTo(24);
		assertThatThrownBy(() -> ClaimRules.hours(0, "hours")).isInstanceOf(Rejection.class);
		assertThatThrownBy(() -> ClaimRules.hours(25, "hours")).isInstanceOf(Rejection.class);
	}

	@Test
	void 만료_시각은_뒤로만_밀리고_만든_뒤_24시간을_넘지_않는다() {
		long created = 1_000_000L;
		assertThat(ClaimRules.extended(created, created + 4 * HOUR, created + HOUR, 4)).isEqualTo(created + 5 * HOUR);
		assertThat(ClaimRules.extended(created, created + 10 * HOUR, created + HOUR, 1)).isEqualTo(created + 10 * HOUR);
		assertThat(ClaimRules.extended(created, created + 22 * HOUR, created + 21 * HOUR, 4))
			.isEqualTo(created + 24 * HOUR);
	}

}
