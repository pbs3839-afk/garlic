package garlic.agentlogin.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.springframework.stereotype.Component;

/** {@link CimdFetcher}를 직접 연 소켓으로 한다. 공개 주소에만 붙고, 정한 시간과 크기 안에서만 읽는다. */
@Component
class HttpCimdFetcher implements CimdFetcher {

	static final int MAX_BYTES = 5 * 1024;

	static final int HEAD_MAX = 8 * 1024;

	static final int WORKERS = 16;

	private static final long LIMIT_MILLIS = 5_000L;

	private static final Pattern STATUS = Pattern.compile("HTTP/1\\.[01] ([0-9]{3})( .*)?");

	private final ThreadPoolExecutor workers = new ThreadPoolExecutor(0, WORKERS, 30, TimeUnit.SECONDS, new SynchronousQueue<>(),
			job -> {
				Thread thread = new Thread(job, "cimd-fetch");
				thread.setDaemon(true);
				return thread;
			});

	private final Predicate<InetAddress> allowed;

	private final int port;

	private final long limitMillis;

	HttpCimdFetcher() {
		this(HttpCimdFetcher::publicAddress, 443, LIMIT_MILLIS);
	}

	HttpCimdFetcher(Predicate<InetAddress> allowed, int port, long limitMillis) {
		this.allowed = allowed;
		this.port = port;
		this.limitMillis = limitMillis;
	}

	@Override
	public String fetch(URI uri) throws IOException {
		long deadline = System.currentTimeMillis() + this.limitMillis;
		AtomicReference<Socket> open = new AtomicReference<>();
		Future<String> job;
		try {
			job = this.workers.submit(() -> exchange(uri, deadline, open));
		}
		catch (RejectedExecutionException e) {
			throw new IOException("문서를 읽는 일이 밀려 있어요");
		}
		try {
			return job.get(this.limitMillis, TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException e) {
			job.cancel(true);
			close(open.get());
			throw new IOException("시간 안에 답하지 않았어요");
		}
		catch (ExecutionException e) {
			if (e.getCause() instanceof IOException io) {
				throw io;
			}
			throw new IOException("읽지 못했어요", e.getCause());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			close(open.get());
			throw new IOException("멈췄어요");
		}
	}

	private String exchange(URI uri, long deadline, AtomicReference<Socket> open) throws IOException {
		String host = uri.getHost();
		InetAddress[] addresses = InetAddress.getAllByName(host);
		for (InetAddress address : addresses) {
			if (!this.allowed.test(address)) {
				throw new IOException("공개 주소가 아니에요");
			}
		}
		try (Socket raw = new Socket(Proxy.NO_PROXY)) {
			open.set(raw);
			left(deadline);
			raw.connect(new InetSocketAddress(addresses[0], this.port), (int) left(deadline));
			raw.setSoTimeout((int) left(deadline));
			try (SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, this.port,
					true)) {
				SSLParameters parameters = tls.getSSLParameters();
				parameters.setEndpointIdentificationAlgorithm("HTTPS");
				tls.setSSLParameters(parameters);
				tls.startHandshake();
				OutputStream out = tls.getOutputStream();
				out.write(("GET " + uri.getRawPath() + " HTTP/1.0\r\nHost: " + host
						+ "\r\nAccept: application/json\r\nUser-Agent: garlic-cimd\r\nConnection: close\r\n\r\n")
					.getBytes(StandardCharsets.US_ASCII));
				out.flush();
				return body(tls.getInputStream(), tls, deadline);
			}
		}
		catch (SocketTimeoutException e) {
			throw new IOException("시간 안에 답하지 않았어요");
		}
	}

	static String body(InputStream in, Socket socket, long deadline) throws IOException {
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		byte[] buffer = new byte[1024];
		int headEnd = -1;
		while (true) {
			if (socket != null) {
				socket.setSoTimeout((int) left(deadline));
			}
			int n = in.read(buffer);
			if (System.currentTimeMillis() >= deadline) {
				throw new IOException("시간 안에 답하지 않았어요");
			}
			if (n < 0) {
				break;
			}
			all.write(buffer, 0, n);
			if (headEnd < 0) {
				headEnd = indexOf(all.toByteArray(), "\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
				if (headEnd < 0 && all.size() > HEAD_MAX) {
					throw new IOException("머리글이 너무 커요");
				}
			}
			if (headEnd >= 0 && all.size() - headEnd - 4 > MAX_BYTES) {
				throw new IOException("문서가 너무 커요");
			}
		}
		if (headEnd < 0) {
			throw new IOException("답이 끝까지 오지 않았어요");
		}
		byte[] bytes = all.toByteArray();
		String[] head = new String(bytes, 0, headEnd, StandardCharsets.ISO_8859_1).split("\r\n");
		Matcher status = STATUS.matcher(head[0]);
		if (!status.matches()) {
			throw new IOException("답의 첫 줄이 HTTP 모양이 아니에요");
		}
		if (!"200".equals(status.group(1))) {
			throw new IOException("답이 " + status.group(1) + "이에요");
		}
		for (int i = 1; i < head.length; i++) {
			String line = head[i].toLowerCase(Locale.ROOT);
			if (line.startsWith("transfer-encoding:")) {
				throw new IOException("나눠 보내는 답은 받지 않아요");
			}
			if (line.startsWith("content-length:")) {
				long length;
				try {
					length = Long.parseLong(line.substring("content-length:".length()).trim());
				}
				catch (NumberFormatException e) {
					throw new IOException("Content-Length가 틀렸어요");
				}
				if (length > MAX_BYTES) {
					throw new IOException("문서가 너무 커요");
				}
			}
		}
		return new String(bytes, headEnd + 4, bytes.length - headEnd - 4, StandardCharsets.UTF_8);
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
			int third = b[2] & 0xff;
			return first != 0 && !(first == 100 && second >= 64 && second <= 127)
					&& !(first == 192 && second == 0 && (third == 0 || third == 2))
					&& !(first == 198 && (second == 18 || second == 19)) && !(first == 198 && second == 51 && third == 100)
					&& !(first == 203 && second == 0 && third == 113) && first < 224;
		}
		if (address instanceof Inet6Address) {
			int first = b[0] & 0xff;
			int second = b[1] & 0xff;
			boolean embedsV4 = true;
			for (int i = 0; i < 10; i++) {
				embedsV4 &= b[i] == 0;
			}
			if (embedsV4 && (((b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) || (b[10] == 0 && b[11] == 0))) {
				return false;
			}
			return (first & 0xfe) != 0xfc && !(first == 0x20 && second == 0x01 && b[2] == 0x0d && (b[3] & 0xff) == 0xb8)
					&& !(first == 0x20 && second == 0x01 && (b[2] & 0xfe) == 0) && !(first == 0x20 && second == 0x02)
					&& !(first == 0x00 && second == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b);
		}
		return false;
	}

	private static void close(Socket socket) {
		if (socket == null) {
			return;
		}
		try {
			socket.close();
		}
		catch (IOException e) {
			return;
		}
	}

	private static long left(long deadline) throws IOException {
		long left = deadline - System.currentTimeMillis();
		if (left <= 0) {
			throw new IOException("시간 안에 답하지 않았어요");
		}
		return left;
	}

	private static int indexOf(byte[] bytes, byte[] target) {
		for (int i = 0; i + target.length <= bytes.length; i++) {
			boolean same = true;
			for (int j = 0; j < target.length && same; j++) {
				same = bytes[i + j] == target[j];
			}
			if (same) {
				return i;
			}
		}
		return -1;
	}

}
