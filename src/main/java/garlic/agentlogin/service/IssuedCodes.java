package garlic.agentlogin.service;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.IssuedCodeDto;
import garlic.agentlogin.dto.TakenCodeDto;

import org.springframework.stereotype.Component;

/** 만들어 준 인증 코드. 메모리에만 1분 두고, 쓴 코드도 기한까지 남겨 다시 오는지 본다. */
@Component
public class IssuedCodes {

	static final long LIFE = 60 * 1000L;

	private static final int MAX = 10_000;

	private static final class Entry {

		final IssuedCodeDto code;

		boolean used;

		Long loginId;

		Entry(IssuedCodeDto code) {
			this.code = code;
		}

	}

	private final Map<String, Entry> codes = new LinkedHashMap<>();

	private final Clock clock;

	public IssuedCodes(Clock clock) {
		this.clock = clock;
	}

	/** 코드를 해시로 담는다. 자리가 없으면 false다. */
	public synchronized boolean put(String codeHash, IssuedCodeDto code) {
		long now = this.clock.millis();
		for (Iterator<Entry> it = this.codes.values().iterator(); it.hasNext();) {
			if (it.next().code.expiresAt() <= now) {
				it.remove();
			}
		}
		if (this.codes.size() >= MAX) {
			return false;
		}
		this.codes.put(codeHash, new Entry(code));
		return true;
	}

	/** 코드를 쓴다. 이미 쓴 코드면 그 코드로 만든 연결 번호를 준다. */
	public synchronized TakenCodeDto take(String codeHash) {
		Entry entry = this.codes.get(codeHash);
		if (entry == null || entry.code.expiresAt() <= this.clock.millis()) {
			return new TakenCodeDto(Optional.empty(), Optional.empty());
		}
		if (entry.used) {
			return new TakenCodeDto(Optional.empty(), Optional.ofNullable(entry.loginId));
		}
		entry.used = true;
		return new TakenCodeDto(Optional.of(entry.code), Optional.empty());
	}

	/** 코드로 만든 연결 번호를 적는다. */
	public synchronized void attach(String codeHash, long loginId) {
		Entry entry = this.codes.get(codeHash);
		if (entry != null) {
			entry.loginId = loginId;
		}
	}

}
