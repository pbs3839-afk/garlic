package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SourceKeyTest {

	@Test
	void IPv4는_그대로_IPv6은_앞의_64비트로_묶는다() {
		assertThat(SourceKey.of("203.0.113.7")).isEqualTo("203.0.113.7");
		assertThat(SourceKey.of("2001:db8:1:2:aaaa::1")).isEqualTo(SourceKey.of("2001:db8:1:2:bbbb::9"));
		assertThat(SourceKey.of("2001:db8:1:2::1")).isNotEqualTo(SourceKey.of("2001:db8:1:3::1"));
	}

	@Test
	void IPv4를_적은_IPv6과_뒤붙이와_빈_주소를_한_가지로_다룬다() {
		assertThat(SourceKey.of("::ffff:203.0.113.7")).isEqualTo("203.0.113.7");
		assertThat(SourceKey.of("fe80::1%eth0")).isEqualTo(SourceKey.of("fe80::2"));
		assertThat(SourceKey.of(null)).isEqualTo("unknown");
		assertThat(SourceKey.of("")).isEqualTo("unknown");
		// 주소가 아닌 글자는 이름을 찾으러 나가지 않고 그대로 쓴다.
		assertThat(SourceKey.of("not-an-address:1")).isEqualTo("not-an-address:1");
	}

	@Test
	void 앞자리_길이를_정하면_IPv6을_그만큼으로_묶는다() {
		assertThat(SourceKey.of("2001:db8:1:2::1", 48)).isEqualTo("2001:db8:1::/48");
		assertThat(SourceKey.of("2001:db8:1:2::1", 48)).isEqualTo(SourceKey.of("2001:db8:1:ffff:aaaa::9", 48));
		assertThat(SourceKey.of("2001:db8:1::1", 48)).isNotEqualTo(SourceKey.of("2001:db8:2::1", 48));
		assertThat(SourceKey.of("2001:db8:1:2::1", 64)).isEqualTo(SourceKey.of("2001:db8:1:2::1"));
		assertThat(SourceKey.of("203.0.113.7", 48)).isEqualTo("203.0.113.7");
		assertThat(SourceKey.of("::ffff:203.0.113.7", 48)).isEqualTo("203.0.113.7");
		assertThat(SourceKey.of(null, 48)).isEqualTo("unknown");
		assertThatThrownBy(() -> SourceKey.of("2001:db8::1", 50)).isInstanceOf(IllegalArgumentException.class);
	}

}
