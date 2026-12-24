package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class HttpCallsTest {

	@Test
	void 본문이_오다_멈추면_제한에서_끝내고_연결을_끊는다() throws Exception {
		try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			CompletableFuture<Integer> closed = CompletableFuture.supplyAsync(() -> stall(server));

			assertThatThrownBy(() -> HttpCalls.send(HttpClient.newHttpClient(), request(server), Duration.ofMillis(500)))
				.isInstanceOf(HttpTimeoutException.class);

			// 부른 쪽이 연결을 끊어서 서버의 읽기가 끝난다
			assertThat(closed.get(10, TimeUnit.SECONDS)).isEqualTo(-1);
		}
	}

	@Test
	void 닿지_못하면_원래의_IO_예외를_던진다() throws Exception {
		ServerSocket gone = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
		HttpRequest request = request(gone);
		gone.close();

		assertThatThrownBy(() -> HttpCalls.send(HttpClient.newHttpClient(), request, Duration.ofSeconds(5)))
			.isInstanceOf(java.net.ConnectException.class);
	}

	/** 본문의 시간을 재지 않는 HttpClient.send를 다시 바로 부르지 않게 한다. */
	@Test
	void 밖으로_나가는_요청은_모두_여기를_거친다() throws IOException {
		List<String> direct;
		try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
			direct = files.filter(file -> file.toString().endsWith(".java"))
				.filter(file -> !file.endsWith("HttpCalls.java"))
				.filter(file -> read(file).contains("BodyHandlers."))
				.map(Path::toString)
				.toList();
		}
		assertThat(direct).isEmpty();
	}

	/** 헤더와 본문 한 글자만 보내고 멈춘다. 상대가 연결을 끊으면 -1을 준다. */
	private static int stall(ServerSocket server) {
		try (Socket socket = server.accept()) {
			InputStream in = socket.getInputStream();
			String request = "";
			while (!request.endsWith("\r\n\r\n")) {
				request += (char) in.read();
			}
			socket.getOutputStream()
				.write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{".getBytes(StandardCharsets.US_ASCII));
			socket.getOutputStream().flush();
			return in.read();
		}
		catch (IOException e) {
			return -1;
		}
	}

	private static HttpRequest request(ServerSocket server) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getLocalPort() + "/"))
			.version(HttpClient.Version.HTTP_1_1)
			.build();
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		}
		catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

}
