package garlic.search;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 시험용 검색 서버. 받은 요청을 남기고, answer가 정한 답을 준다. */
public final class FakeSearchServer implements AutoCloseable {

	/** 답 하나. delayMillis만큼 기다렸다가 준다. 음수면 헤더를 먼저 주고 그만큼 기다렸다가 본문을 준다. */
	public record Answer(int status, String body, long delayMillis) {

		public static Answer ids(String... ids) {
			StringBuilder body = new StringBuilder("{\"engine\":\"fake\",\"results\":[");
			for (int i = 0; i < ids.length; i++) {
				body.append(i == 0 ? "" : ",").append("{\"id\":\"").append(ids[i]).append("\",\"score\":0.5}");
			}
			return new Answer(200, body.append("]}").toString(), 0);
		}

		public static Answer status(int status) {
			return new Answer(status, "{}", 0);
		}

	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpServer server;

	public final List<JsonNode> requests = new CopyOnWriteArrayList<>();

	public volatile Function<JsonNode, Answer> answer = request -> Answer.ids();

	public FakeSearchServer() {
		try {
			this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		this.server.createContext("/v1/rank", exchange -> {
			JsonNode request = JSON.readTree(exchange.getRequestBody().readAllBytes());
			this.requests.add(request);
			Answer answer = this.answer.apply(request);
			pause(answer.delayMillis());
			byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			try {
				exchange.sendResponseHeaders(answer.status(), body.length);
				try (OutputStream out = exchange.getResponseBody()) {
					if (answer.delayMillis() < 0) {
						out.write(body, 0, 1);
						out.flush();
						pause(-answer.delayMillis());
						out.write(body, 1, body.length - 1);
						return;
					}
					out.write(body);
				}
			}
			catch (IOException e) {
				// 부른 쪽이 시간 초과로 먼저 끊었다.
			}
		});
		this.server.start();
	}

	private static void pause(long millis) {
		if (millis <= 0) {
			return;
		}
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public String url() {
		return "http://127.0.0.1:" + this.server.getAddress().getPort();
	}

	/** 남긴 요청을 지우고 기본 답(빈 결과)으로 돌린다. */
	public void reset() {
		this.requests.clear();
		this.answer = request -> Answer.ids();
	}

	@Override
	public void close() {
		this.server.stop(0);
	}

}
