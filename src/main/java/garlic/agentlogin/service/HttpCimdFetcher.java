package garlic.agentlogin.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

@Component
class HttpCimdFetcher implements CimdFetcher {

	static final int MAX_BYTES = 5 * 1024;

	private static final long LIMIT_MILLIS = 5_000L;

	private final HttpClient http = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(3))
		.followRedirects(HttpClient.Redirect.NEVER)
		.proxy(HttpClient.Builder.NO_PROXY)
		.build();

	@Override
	public String fetch(URI uri) throws IOException {
		for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
			if (!publicAddress(address)) {
				throw new IOException("공개 주소가 아니에요");
			}
		}
		HttpRequest request = HttpRequest.newBuilder(uri)
			.timeout(Duration.ofMillis(LIMIT_MILLIS))
			.header("Accept", "application/json")
			.header("User-Agent", "garlic-cimd")
			.GET()
			.build();
		long deadline = System.currentTimeMillis() + LIMIT_MILLIS;
		HttpResponse<InputStream> response = wait(this.http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()),
				deadline);
		try (InputStream body = response.body()) {
			if (response.statusCode() != 200) {
				throw new IOException("답이 " + response.statusCode() + "이에요");
			}
			long length = response.headers().firstValueAsLong("Content-Length").orElse(-1);
			if (length > MAX_BYTES) {
				throw new IOException("문서가 너무 커요");
			}
			byte[] bytes = wait(CompletableFuture.supplyAsync(() -> read(body)), deadline);
			if (bytes.length > MAX_BYTES) {
				throw new IOException("문서가 너무 커요");
			}
			return new String(bytes, StandardCharsets.UTF_8);
		}
	}

	static boolean publicAddress(InetAddress address) {
		if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return false;
		}
		byte[] b = address.getAddress();
		if (address instanceof Inet4Address) {
			int first = b[0] & 0xff;
			int second = b[1] & 0xff;
			return first != 0 && !(first == 100 && second >= 64 && second <= 127) && !(first == 192 && second == 0 && b[2] == 0)
					&& !(first == 198 && (second == 18 || second == 19)) && first < 224;
		}
		if (address instanceof Inet6Address) {
			int first = b[0] & 0xff;
			boolean mapped = true;
			for (int i = 0; i < 10; i++) {
				mapped &= b[i] == 0;
			}
			if (mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
				return false;
			}
			return (first & 0xfe) != 0xfc && !(first == 0x20 && (b[1] & 0xff) == 0x01 && b[2] == 0x0d && (b[3] & 0xff) == 0xb8)
					&& !(first == 0x00 && b[1] == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b);
		}
		return false;
	}

	private static byte[] read(InputStream body) {
		try {
			return body.readNBytes(MAX_BYTES + 1);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static <T> T wait(CompletableFuture<T> future, long deadline) throws IOException {
		try {
			return future.get(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException e) {
			future.cancel(true);
			throw new IOException("시간 안에 답하지 않았어요");
		}
		catch (ExecutionException e) {
			throw new IOException("읽지 못했어요", e.getCause());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("멈췄어요");
		}
	}

}
