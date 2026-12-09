package garlic.login.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GoogleProviderTest {

	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void 토큰_답에서_id_token을_꺼낸다() {
		assertThat(GoogleProvider.idToken(this.json, "{\"id_token\":\"abc\"}")).isEqualTo("abc");
	}

	@Test
	void JSON이_아닌_답도_다른_실패와_같은_거절이다() {
		assertThatThrownBy(() -> GoogleProvider.idToken(this.json, "<html>bad gateway</html>"))
			.isInstanceOf(IdTokens.Refused.class);
		assertThatThrownBy(() -> GoogleProvider.idToken(this.json, "{\"access_token\":\"x\"}"))
			.isInstanceOf(IdTokens.Refused.class);
	}

}
