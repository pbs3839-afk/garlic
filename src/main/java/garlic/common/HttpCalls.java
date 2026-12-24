package garlic.common;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 밖으로 나가는 요청을 보낸다. {@link HttpRequest.Builder#timeout}은 응답 헤더가 올 때까지만 재서, 본문이 오다 멈추면
 * {@link HttpClient#send}가 끝없이 기다린다. 여기서는 본문을 다 받을 때까지 잰다.
 */
public final class HttpCalls {

	private HttpCalls() {
	}

	/** 요청을 보내고 본문을 UTF-8 글로 받는다. limit 안에 다 받지 못하면 연결을 끊고 {@link HttpTimeoutException}을 던진다. */
	public static HttpResponse<String> send(HttpClient http, HttpRequest request, Duration limit)
			throws IOException, InterruptedException {
		CompletableFuture<HttpResponse<String>> call = http.sendAsync(request,
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		try {
			return call.get(limit.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException e) {
			throw new HttpTimeoutException("응답을 다 받지 못했다");
		}
		catch (ExecutionException e) {
			if (e.getCause() instanceof IOException cause) {
				throw cause;
			}
			throw new IOException(e.getCause());
		}
		finally {
			// 이미 끝났으면 아무 일도 하지 않는다. 시간이 넘었거나 기다리다 멈췄으면 연결을 놓는다
			call.cancel(true);
		}
	}

}
