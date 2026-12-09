package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SecretsTest {

	private static final String TAIL = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_";

	@Test
	void Garlic이_발급한_토큰은_머리글자와_상관없이_잡는다() {
		assertThat(Secrets.looksLikeSecret("garlic_m_" + TAIL)).isTrue();
		assertThat(Secrets.looksLikeSecret("접속 토큰은 garlic_t_" + TAIL + " 이다")).isTrue();
		assertThat(Secrets.looksLikeSecret("refresh: garlic_r_" + TAIL)).isTrue();
	}

	@Test
	void 밑줄이_붙은_환경_변수_이름과_값을_같이_적으면_잡는다() {
		assertThat(Secrets.looksLikeSecret("GARLIC_TOKEN=abcdef1234567890")).isTrue();
		assertThat(Secrets.looksLikeSecret("export DB_PASSWORD=\"s3cretValue1234\"")).isTrue();
		assertThat(Secrets.looksLikeSecret("token: abcdef1234567890")).isTrue();
	}

	@Test
	void 자리_표시와_보통_글은_통과시킨다() {
		assertThat(Secrets.looksLikeSecret("GARLIC_TOKEN=${GARLIC_TOKEN}")).isFalse();
		assertThat(Secrets.looksLikeSecret("환경 변수 GARLIC_TOKEN 에 토큰을 넣는다")).isFalse();
		assertThat(Secrets.looksLikeSecret("토큰 갱신 흐름을 고쳤다. garlic_t_ 앞머리를 확인한다.")).isFalse();
		assertThat(Secrets.looksLikeSecret("TOKEN_FILE=/home/user/garlic/token.txt")).isFalse();
		assertThat(Secrets.looksLikeSecret((String) null)).isFalse();
	}

	@Test
	void 이름에_밑줄이_붙어도_짧은_값과_흔한_자리_표시는_통과시킨다() {
		assertThat(Secrets.looksLikeSecret("csrf_token: value")).isFalse();
		assertThat(Secrets.looksLikeSecret("다음 쪽은 next_page_token=abc 로 받는다")).isFalse();
		assertThat(Secrets.looksLikeSecret("GARLIC_TOKEN=your-token-here")).isFalse();
		assertThat(Secrets.looksLikeSecret("api_key: xxxxxxxxxxxxxxxx")).isFalse();
		assertThat(Secrets.looksLikeSecret("DB_PASSWORD=changeme-please")).isFalse();
		assertThat(Secrets.looksLikeSecret("SECRET=example-secret-value")).isFalse();
	}

	@Test
	void 자리_표시가_아닌_긴_값은_그대로_잡는다() {
		assertThat(Secrets.looksLikeSecret("csrf_token: 8f3kZ9qLm2Xv7Rt1")).isTrue();
		assertThat(Secrets.looksLikeSecret("GARLIC_TOKEN=yK3pQ8sLm2Xv7Rt1aB")).isTrue();
		assertThat(Secrets.looksLikeSecret("password: Xv7Rt1aBkZ9qLm2")).isTrue();
	}

}
