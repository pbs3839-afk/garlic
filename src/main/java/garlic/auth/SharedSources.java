package garlic.auth;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SharedSources {

	private static final Pattern LITERAL = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

	private final List<Range> ranges = new ArrayList<>();

	public SharedSources(@Value("${garlic.agent-login.shared-sources:160.79.104.0/21}") List<String> cidrs) {
		for (String cidr : cidrs) {
			if (!cidr.isBlank()) {
				this.ranges.add(Range.parse(cidr.trim()));
			}
		}
	}

	public boolean shared(String address) {
		return rangeOf(address).isPresent();
	}

	public Optional<String> rangeOf(String address) {
		byte[] bytes = bytes(address);
		if (bytes == null) {
			return Optional.empty();
		}
		return this.ranges.stream().filter(range -> range.contains(bytes)).map(Range::text).findFirst();
	}

	private static byte[] bytes(String address) {
		if (address == null || !LITERAL.matcher(address).matches()) {
			return null;
		}
		try {
			return InetAddress.getByName(address).getAddress();
		}
		catch (UnknownHostException e) {
			return null;
		}
	}

	record Range(String text, byte[] network, int bits) {

		static Range parse(String cidr) {
			int slash = cidr.indexOf('/');
			byte[] network = (slash < 0) ? null : bytes(cidr.substring(0, slash));
			if (network == null) {
				throw new IllegalArgumentException("garlic.agent-login.shared-sources는 주소/길이 모양으로 적어 주세요: " + cidr);
			}
			int bits = Integer.parseInt(cidr.substring(slash + 1));
			if (bits < 0 || bits > network.length * 8) {
				throw new IllegalArgumentException("garlic.agent-login.shared-sources의 길이가 틀렸어요: " + cidr);
			}
			return new Range(cidr, network, bits);
		}

		boolean contains(byte[] address) {
			if (address.length != this.network.length) {
				return false;
			}
			for (int i = 0; i < this.bits; i++) {
				int mask = 0x80 >> (i % 8);
				if ((address[i / 8] & mask) != (this.network[i / 8] & mask)) {
					return false;
				}
			}
			return true;
		}

	}

}
