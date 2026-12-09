package garlic.auth;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * 요청을 보낸 주소를 "보낸 곳" 하나로 묶는다. 틀린 횟수, 쌓인 로그인, 클라이언트 등록 수를 셀 때 모두 이것을 쓴다.
 *
 * <p>IPv4는 그대로 쓴다. IPv6은 앞의 64비트가 같으면 한 곳으로 본다. 한 사람이 그 뒤의 주소를 마음대로 바꿀 수 있기
 * 때문이다. {@code ::ffff:} 로 적힌 IPv4는 IPv4로 보고, {@code %eth0} 같은 뒤붙이는 뗀다. 주소가 없으면 "unknown",
 * 읽지 못하는 글자는 그대로 쓴다.
 *
 * <p>클라이언트 등록 수처럼 더 넓게 묶어야 하는 곳은 {@link #of(String, int)}로 앞자리 길이를 정한다.
 */
public final class SourceKey {

	private SourceKey() {
	}

	public static String of(String address) {
		return of(address, 64);
	}

	/**
	 * IPv6을 앞의 prefixBits 비트로 묶는다. IPv4와 읽지 못하는 글자는 {@link #of(String)}와 같게 다룬다. prefixBits는 16에서
	 * 128 사이의 16의 배수만 받는다.
	 */
	public static String of(String address, int prefixBits) {
		if (prefixBits < 16 || prefixBits > 128 || prefixBits % 16 != 0) {
			throw new IllegalArgumentException("prefixBits는 16에서 128 사이의 16의 배수여야 한다: " + prefixBits);
		}
		if (address == null || address.isEmpty()) {
			return "unknown";
		}
		int zone = address.indexOf('%');
		String literal = (zone < 0) ? address : address.substring(0, zone);
		if (literal.indexOf(':') < 0 || !literal.matches("[0-9A-Fa-f:.]{2,45}")) {
			return address;
		}
		try {
			// 숫자로만 적힌 주소라서 이름을 찾으러 나가지 않는다.
			InetAddress parsed = InetAddress.getByName(literal);
			if (!(parsed instanceof Inet6Address)) {
				return parsed.getHostAddress();
			}
			byte[] bytes = parsed.getAddress();
			StringBuilder prefix = new StringBuilder();
			for (int i = 0; i < prefixBits / 8; i += 2) {
				prefix.append(Integer.toHexString(((bytes[i] & 0xff) << 8) | (bytes[i + 1] & 0xff))).append(':');
			}
			return prefix.append(":/").append(prefixBits).toString();
		}
		catch (UnknownHostException e) {
			return address;
		}
	}

}
