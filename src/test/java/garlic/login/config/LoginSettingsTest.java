package garlic.login.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;

import garlic.login.service.FakeProvider;
import garlic.login.service.GoogleProvider;
import garlic.login.service.PendingLogins;
import org.junit.jupiter.api.Test;

class LoginSettingsTest {

	private static LoginSettings settings(String publicUrl, String clientId, String secret, boolean fake, boolean hsts) {
		return new LoginSettings(Clock.systemUTC(), publicUrl, clientId, secret, fake, hsts, Duration.ofDays(7));
	}

	@Test
	void 가짜_로그인은_로컬에서만_켠다() {
		assertThat(settings("", "", "", true, false).provider()).containsInstanceOf(FakeProvider.class);
		assertThat(settings("http://localhost:8080", "", "", true, false).provider()).containsInstanceOf(FakeProvider.class);
		assertThatThrownBy(() -> settings("", "", "", true, true)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> settings("", "test-client-id", "test-secret", true, false))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> settings("https://garlic.example.test", "", "", true, false))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void 구글_로그인에는_비밀_값과_https_공개_주소가_있어야_한다() {
		assertThat(settings("https://garlic.example.test", "test-client-id", "test-secret", false, true).provider())
			.containsInstanceOf(GoogleProvider.class);
		assertThatThrownBy(() -> settings("https://garlic.example.test", "test-client-id", "", false, true))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> settings("", "test-client-id", "test-secret", false, true))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> settings("http://garlic.example.test", "test-client-id", "test-secret", false, true))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> settings("https://garlic.example.test/app", "test-client-id", "test-secret", false, true))
			.isInstanceOf(IllegalStateException.class);
		assertThat(settings("", "", "", false, false).provider()).isEmpty();
	}

	@Test
	void 한_곳에서_시작해_둔_로그인은_스무_개까지다() {
		PendingLogins pending = new PendingLogins(Clock.systemUTC());
		for (int i = 0; i < 20; i++) {
			assertThat(pending.put("10.0.0.1", "state-" + i, "h", "n", "v", "/", "r")).isTrue();
		}
		assertThat(pending.put("10.0.0.1", "state-20", "h", "n", "v", "/", "r")).isFalse();
		assertThat(pending.put("10.0.0.2", "state-other", "h", "n", "v", "/", "r")).isTrue();
		assertThat(pending.take("state-0")).isPresent();
		assertThat(pending.take("state-0")).isEmpty();
		assertThat(pending.put("10.0.0.1", "state-21", "h", "n", "v", "/", "r")).isTrue();
	}

}
