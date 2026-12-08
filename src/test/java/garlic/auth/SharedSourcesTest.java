package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class SharedSourcesTest {

	@Test
	void Claude가_내보내는_주소_범위만_같이_쓰는_곳으로_본다() {
		SharedSources shared = new SharedSources(List.of("160.79.104.0/21"));
		assertThat(shared.rangeOf("160.79.104.0")).hasValue("160.79.104.0/21");
		assertThat(shared.shared("160.79.111.255")).isTrue();
		assertThat(shared.shared("::ffff:160.79.105.1")).isTrue();

		assertThat(shared.shared("160.79.112.0")).isFalse();
		assertThat(shared.shared("160.79.103.255")).isFalse();
		assertThat(shared.shared("2001:db8::1")).isFalse();
		assertThat(shared.shared("claude.ai")).isFalse();
		assertThat(shared.shared(null)).isFalse();
	}

	@Test
	void 범위는_여럿이거나_없을_수_있고_틀리게_적으면_뜨지_않는다() {
		SharedSources two = new SharedSources(List.of("198.51.100.0/24", "2001:db8::/32"));
		assertThat(two.rangeOf("2001:db8:1::5")).hasValue("2001:db8::/32");
		assertThat(two.shared("198.51.100.7")).isTrue();
		assertThat(new SharedSources(List.of("")).shared("160.79.104.1")).isFalse();

		assertThatThrownBy(() -> new SharedSources(List.of("160.79.104.0"))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SharedSources(List.of("160.79.104.0/33"))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SharedSources(List.of("claude.ai/21"))).isInstanceOf(IllegalArgumentException.class);
	}

}
