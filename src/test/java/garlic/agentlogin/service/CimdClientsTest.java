package garlic.agentlogin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;

import org.junit.jupiter.api.Test;

class CimdClientsTest {

	@Test
	void client_id_주소는_https의_정해진_모양만_받는다() {
		assertThat(CimdClients.checkUrl("https://claude.ai/oauth/claude-code-client-metadata")).isPresent();
		assertThat(CimdClients.checkUrl("https://client.example:443/meta.json")).isPresent();

		assertThat(CimdClients.checkUrl("http://client.example/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example:8443/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://user@client.example/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/meta.json?x=1")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/meta.json#x")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/a/../meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/a/./meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/a/%2e%2e/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://127.0.0.1/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://[::1]/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://localhost/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://Client.Example/meta.json")).isEmpty();
		assertThat(CimdClients.checkUrl("https://client.example/" + "a".repeat(260))).isEmpty();
	}

	@Test
	void 안쪽_id는_주소마다_정해지고_등록_id_규칙에_맞는다() {
		String id = CimdClients.internalId("https://claude.ai/oauth/claude-code-client-metadata");
		assertThat(id).startsWith("cimd_").hasSize(48).matches("[A-Za-z0-9_-]{20,64}");
		assertThat(CimdClients.internalId("https://claude.ai/oauth/claude-code-client-metadata")).isEqualTo(id);
		assertThat(CimdClients.internalId("https://claude.ai/oauth/other")).isNotEqualTo(id);
	}

	@Test
	void 문서는_자기_주소와_돌아갈_주소와_비밀_없음을_확인한다() {
		String url = "https://claude.ai/oauth/claude-code-client-metadata";
		String good = """
				{"client_id":"%s","client_name":"Claude Code","redirect_uris":["http://localhost/callback","http://127.0.0.1/callback"],
				 "grant_types":["authorization_code","refresh_token"],"response_types":["code"],"token_endpoint_auth_method":"none"}
				""".formatted(url);
		assertThat(CimdClients.parse(url, good).redirects()).containsExactly("http://localhost/callback", "http://127.0.0.1/callback");
		assertThat(CimdClients.parse(url, good).name()).isEqualTo("Claude Code");

		assertThatThrownBy(() -> CimdClients.parse(url, good.replace(url, url + "x"))).hasMessageContaining("client_id");
		assertThatThrownBy(() -> CimdClients.parse(url, good.replace("\"none\"", "\"client_secret_basic\"")))
			.hasMessageContaining("none");
		assertThatThrownBy(() -> CimdClients.parse(url, good.replace("\"client_name\"", "\"client_secret\":\"s\",\"client_name\"")))
			.hasMessageContaining("비밀");
		assertThatThrownBy(() -> CimdClients.parse(url, good.replace("http://localhost/callback", "https://evil.example/cb")))
			.hasMessageContaining("돌아갈 주소");
		assertThatThrownBy(() -> CimdClients.parse(url, good.replace("\"refresh_token\"]", "\"client_credentials\"]")))
			.hasMessageContaining("grant_types");
		assertThatThrownBy(() -> CimdClients.parse(url, "[]")).hasMessageContaining("객체");
		assertThatThrownBy(() -> CimdClients.parse(url, "{")).hasMessageContaining("JSON");
	}

	@Test
	void 비공개_주소는_읽으러_가지_않는다() throws Exception {
		for (String address : new String[] { "127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1",
				"0.0.0.0", "198.18.0.1", "224.0.0.1", "::1", "fe80::1", "fd00::1", "::ffff:10.0.0.1", "2001:db8::1" }) {
			assertThat(HttpCimdFetcher.publicAddress(InetAddress.getByName(address))).as(address).isFalse();
		}
		assertThat(HttpCimdFetcher.publicAddress(InetAddress.getByName("160.79.104.10"))).isTrue();
		assertThat(HttpCimdFetcher.publicAddress(InetAddress.getByName("2606:4700::1"))).isTrue();

		assertThatThrownBy(() -> new HttpCimdFetcher().fetch(URI.create("https://localhost/meta.json")))
			.isInstanceOf(IOException.class)
			.hasMessageContaining("공개 주소가 아니에요");
	}

}
