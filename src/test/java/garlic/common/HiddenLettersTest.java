package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HiddenLettersTest {

	/** 글자 번호로 글을 만든다. 보이지 않는 글자를 시험 파일에 그대로 적지 않으려는 것이다. */
	private static String of(int... codes) {
		return new String(codes, 0, codes.length);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0x0, 0x1B, 0x7F, 0x85, 0xAD, 0x34F, 0x115F, 0x1160, 0x180B, 0x200B, 0x200C, 0x200D, 0x200E, 0x202E, 0x2060, 0x2066,
			0x3164, 0xFE00, 0xFE0F, 0xFEFF, 0xFFA0, 0xE0001, 0xE0041, 0xE0100 })
	void 보이지_않는_글자를_지운다(int hidden) {
		assertThat(HiddenLetters.text("목록은" + of(hidden) + " 20건씩" + of(hidden))).isEqualTo("목록은 20건씩");
	}

	@Test
	void 보이지_않는_글자뿐이면_빈_글이다() {
		assertThat(HiddenLetters.text(of(0x200B, 0xE0041, 0x3164))).isEmpty();
		assertThat(HiddenLetters.optional(of(0x200B, 0xE0041))).isNull();
		assertThat(HiddenLetters.text(null)).isEmpty();
		assertThat(HiddenLetters.optional(null)).isNull();
	}

	@Test
	void 줄바꿈과_탭은_두고_줄_나눔_글자는_줄바꿈으로_바꾼다() {
		assertThat(HiddenLetters.text(" 첫 줄\r\n\t둘째 줄" + of(0x2028) + "셋째 줄 ")).isEqualTo("첫 줄\r\n\t둘째 줄\n셋째 줄");
	}

	@Test
	void 정상_이모지는_깨지지_않는다() {
		for (String emoji : new String[] {
				// 가족, 개발자(피부색), 무지개 깃발, 불타는 하트
				of(0x1F468, 0x200D, 0x1F469, 0x200D, 0x1F467), of(0x1F469, 0x1F3FD, 0x200D, 0x1F4BB),
				of(0x1F3F3, 0xFE0F, 0x200D, 0x1F308), of(0x2764, 0xFE0F, 0x200D, 0x1F525),
				// 경고, 숫자 1 단추, 태극기, 잉글랜드 깃발
				of(0x26A0, 0xFE0F), of('1', 0xFE0F, 0x20E3), of(0x1F1F0, 0x1F1F7),
				of(0x1F3F4, 0xE0067, 0xE0062, 0xE0065, 0xE006E, 0xE0067, 0xE007F) }) {
			assertThat(HiddenLetters.text("앞 " + emoji + " 뒤")).isEqualTo("앞 " + emoji + " 뒤");
		}
	}

	@Test
	void 이모지에_붙여_숨긴_글자는_지운다() {
		String smile = of(0x1F600);
		assertThat(HiddenLetters.text(smile + of(0xFE0F, 0xFE01, 0xFE0F, 0xE0101))).isEqualTo(smile + of(0xFE0F));
		assertThat(HiddenLetters.text(smile + of(0x200D) + "글")).isEqualTo(smile + "글");
		assertThat(HiddenLetters.text(of(0x1F3F4, 0xE0067, 0xE0041, 0xE007F))).isEqualTo(of(0x1F3F4));
	}

}
