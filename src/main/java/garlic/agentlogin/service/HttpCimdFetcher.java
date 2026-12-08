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

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.springframework.stereotype.Component;

@Component
class HttpCimdFetcher implements CimdFetcher {

	static final int MAX_BYTES = 5 * 1024;

	static final int HEAD_MAX = 8 * 1024;

	private static final int PORT = 443;

	private static final long LIMIT_MILLIS = 5_000L;

	@Override
	public String fetch(URI uri) throws IOException {
		long deadline = System.currentTimeMillis() + LIMIT_MILLIS;
		String host = uri.getHost();
		InetAddress[] addresses = InetAddress.getAllByName(host);
		for (InetAddress address : addresses) {
			if (!publicAddress(address)) {
				throw new IOException("공개 주소가 아니에요");
			}
		}
		try (Socket raw = new Socket(Proxy.NO_PROXY)) {
			raw.connect(new InetSocketAddress(addresses[0], PORT), (int) left(deadline));
			raw.setSoTimeout((int) left(deadline));
			try (SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, PORT,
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
		String[] status = head[0].split(" ");
		if (status.length < 2 || !status[0].startsWith("HTTP/1.") || !"200".equals(status[1])) {
			throw new IOException("답이 " + (status.length < 2 ? head[0] : status[1]) + "이에요");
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
					&& !(first == 0x20 && second == 0x01 && b[2] == 0 && b[3] == 0) && !(first == 0x20 && second == 0x02)
					&& !(first == 0x00 && second == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b);
		}
		return false;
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
