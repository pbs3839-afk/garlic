package garlic.agentlogin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.AgentClientDto;
import garlic.agentlogin.repository.AgentClientRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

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
		assertThat(CimdClients.parse(url, good.replace("http://localhost/callback", "https://evil.example/cb")).redirects())
			.as("받을 수 없는 주소는 빼고 받는다").containsExactly("http://127.0.0.1/callback");
		assertThatThrownBy(() -> CimdClients.parse(url, good.replace("\"http://localhost/callback\",\"http://127.0.0.1/callback\"",
				"\"https://evil.example/cb\""))).hasMessageContaining("받을 수 있는 것이 없어요");
		assertThatThrownBy(() -> CimdClients.parse(url, good.replace("\"refresh_token\"]", "\"client_credentials\"]")))
			.hasMessageContaining("grant_types");
		assertThatThrownBy(() -> CimdClients.parse(url, "[]")).hasMessageContaining("객체");
		assertThatThrownBy(() -> CimdClients.parse(url, "{")).hasMessageContaining("JSON");
	}

	@Test
	void 비공개_주소는_읽으러_가지_않는다() throws Exception {
		for (String address : new String[] { "127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1",
				"0.0.0.0", "198.18.0.1", "224.0.0.1", "::1", "fe80::1", "fd00::1", "::ffff:10.0.0.1", "2001:db8::1", "192.0.2.1", "198.51.100.1", "203.0.113.1", "::a00:1", "64:ff9b::a00:1",
				"64:ff9b:1::a00:1", "2002:a00:1::1", "2001:0:1::1", "2001:2::1", "2001:10::1" }) {
			assertThat(HttpCimdFetcher.publicAddress(InetAddress.getByName(address))).as(address).isFalse();
		}
		assertThat(HttpCimdFetcher.publicAddress(InetAddress.getByName("160.79.104.10"))).isTrue();
		assertThat(HttpCimdFetcher.publicAddress(InetAddress.getByName("2606:4700::1"))).isTrue();

		assertThatThrownBy(() -> new HttpCimdFetcher().fetch(URI.create("https://localhost/meta.json")))
			.isInstanceOf(IOException.class)
			.hasMessageContaining("공개 주소가 아니에요");
	}

	@Test
	void 답은_200과_5KB_안의_본문만_받는다() throws Exception {
		long later = System.currentTimeMillis() + 5_000;
		assertThat(HttpCimdFetcher.body(stream("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}"), null, later)).isEqualTo("{}");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 302 Found\r\nLocation: https://10.0.0.1/\r\n\r\n"), null,
				later)).hasMessageContaining("302");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 500 Oops\r\n\r\n{}"), null, later))
			.hasMessageContaining("500");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 200 OK\r\nContent-Length: 6000\r\n\r\n{}"), null, later))
			.hasMessageContaining("너무 커요");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 200 OK\r\n\r\n" + "a".repeat(HttpCimdFetcher.MAX_BYTES + 1)),
				null, later)).hasMessageContaining("너무 커요");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 200 OK\r\nX: " + "a".repeat(HttpCimdFetcher.HEAD_MAX)),
				null, later)).hasMessageContaining("머리글");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2\r\n{}"), null,
				later)).hasMessageContaining("나눠");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 200 OK\r\n"), null, later)).hasMessageContaining("끝까지");
		assertThatThrownBy(() -> HttpCimdFetcher.body(stream("HTTP/1.1 2\n00 OK\r\n\r\n{}"), null, later))
			.hasMessage("답의 첫 줄이 HTTP 모양이 아니에요");
	}

	@Test
	void 조금씩_흘려_보내도_정한_시간이_지나면_그만_읽는다() {
		InputStream slow = new InputStream() {
			@Override
			public int read() throws IOException {
				try {
					Thread.sleep(30);
				}
				catch (InterruptedException e) {
					throw new IOException(e);
				}
				return 'a';
			}

			@Override
			public int read(byte[] b, int off, int len) throws IOException {
				b[off] = (byte) read();
				return 1;
			}
		};
		assertThatThrownBy(() -> HttpCimdFetcher.body(slow, null, System.currentTimeMillis() + 200))
			.hasMessageContaining("시간");
	}

	@Test
	void TLS_안에서_조금씩_흘려_보내도_정한_시간에_끊는다() throws Exception {
		try (ServerSocket server = new ServerSocket(0)) {
			Thread drip = new Thread(() -> {
				try (Socket peer = server.accept(); OutputStream out = peer.getOutputStream()) {
					out.write(new byte[] { 0x16, 0x03, 0x03, 0x3f, (byte) 0xff });
					while (true) {
						out.write(0);
						out.flush();
						Thread.sleep(100);
					}
				}
				catch (IOException | InterruptedException e) {
					return;
				}
			});
			drip.setDaemon(true);
			drip.start();
			long started = System.currentTimeMillis();
			assertThatThrownBy(() -> new HttpCimdFetcher(address -> true, server.getLocalPort(), 800)
				.fetch(URI.create("https://localhost/meta.json"))).hasMessageContaining("시간");
			assertThat(System.currentTimeMillis() - started).isLessThan(3_000);
		}
	}

	@Test
	void 한_곳에서_20번_전체에서_300번까지만_새로_읽고_틀린_문서는_1분_기억한다() {
		Documents documents = new Documents();
		CimdClients clients = new CimdClients(documents, stored());
		long now = 1_000_000L;
		for (int i = 0; i < CimdClients.FETCH_PER_SOURCE; i++) {
			assertThat(clients.resolve(url(i), "1.1.1.1", now).client()).isNotNull();
		}
		assertThat(clients.resolve(url(99), "1.1.1.1", now).problem()).contains("너무 자주");
		assertThat(clients.resolve(url(0), "1.1.1.1", now).client()).as("읽어 둔 문서는 한도와 상관없다").isNotNull();

		for (int i = 100; i < 100 + CimdClients.FETCH_PER_HOUR - CimdClients.FETCH_PER_SOURCE; i++) {
			assertThat(clients.resolve(url(i), "2.2.2." + (i % 200), now).client()).isNotNull();
		}
		assertThat(clients.resolve(url(999), "3.3.3.3", now).problem()).contains("너무 자주");
		assertThat(clients.resolve(url(999), "3.3.3.3", now + 3_600_001L).client()).isNotNull();

		String broken = "https://client.example/broken.json";
		documents.failing.add(broken);
		int before = documents.reads;
		assertThat(clients.resolve(broken, "4.4.4.4", now).problem()).contains("읽지 못했어요");
		assertThat(clients.resolve(broken, "4.4.4.4", now + 59_000).problem()).contains("읽지 못했어요");
		assertThat(documents.reads).isEqualTo(before + 1);
		clients.resolve(broken, "4.4.4.4", now + 60_000);
		assertThat(documents.reads).isEqualTo(before + 2);
	}

	@Test
	void 새로_읽지_못하면_하루_안에_받은_정상_문서를_쓰고_틀린_문서로_바뀌면_쓰지_않는다() {
		Documents documents = new Documents();
		CimdClients clients = new CimdClients(documents, stored());
		long now = 1_000_000L;
		String url = url(1);
		assertThat(clients.resolve(url, "1.1.1.1", now).client()).isNotNull();

		long later = now + CimdClients.GOOD_LIFE;
		for (int i = 0; i < CimdClients.FETCH_PER_SOURCE; i++) {
			clients.resolve(url(100 + i), "1.1.1.1", later);
		}
		assertThat(clients.resolve(url, "1.1.1.1", later).client()).as("한도에 닿아도 전에 받은 문서를 쓴다").isNotNull();

		documents.failing.add(url);
		assertThat(clients.resolve(url, "5.5.5.5", later).client()).as("읽지 못해도 전에 받은 문서를 쓴다").isNotNull();
		assertThat(clients.resolve(url, "5.5.5.5", now + CimdClients.GOOD_LIFE + CimdClients.STALE_LIFE).problem())
			.contains("읽지 못했어요");

		String changed = url(2);
		assertThat(clients.resolve(changed, "6.6.6.6", now).client()).isNotNull();
		documents.bodies.put(changed, "{}");
		assertThat(clients.resolve(changed, "6.6.6.6", later).problem()).contains("틀렸어요");
	}

	private static String url(int i) {
		return "https://client.example/m" + i + ".json";
	}

	private static InputStream stream(String text) {
		return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
	}

	private static AgentClientRepository stored() {
		AgentClientRepository repository = Mockito.mock(AgentClientRepository.class);
		Mockito.when(repository.find(Mockito.anyString()))
			.thenAnswer(call -> Optional.of(new AgentClientDto(call.getArgument(0), "프로그램", List.of(), 1L, 1L)));
		return repository;
	}

	private static final class Documents implements CimdFetcher {

		final Map<String, String> bodies = new HashMap<>();

		final java.util.Set<String> failing = new java.util.HashSet<>();

		int reads;

		@Override
		public String fetch(URI uri) throws IOException {
			this.reads++;
			String url = uri.toString();
			if (this.failing.contains(url)) {
				throw new IOException("안 열림");
			}
			return this.bodies.getOrDefault(url, """
					{"client_id":"%s","redirect_uris":["https://claude.ai/api/mcp/auth_callback"],
					 "grant_types":["authorization_code","refresh_token"],"response_types":["code"],"token_endpoint_auth_method":"none"}
					""".formatted(url));
		}

	}

}
