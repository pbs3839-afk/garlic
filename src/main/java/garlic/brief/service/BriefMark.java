package garlic.brief.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * brief의 기준 값. brief를 부른 시각과 구역마다의 지문(짧은 해시)을 한 줄로 적는다. 서버는 아무것도 저장하지 않는다.
 * 같은 대화에서 brief를 다시 부를 때 이 값을 since로 받으면, 지문이 같은 구역은 "지난 brief와 같다"로 줄이고
 * 시각 뒤에 생긴 기록만 싣는다. 지문은 구역의 목록 전체로 만들어서 빠진 항목(반려, 폐기, 끝난 표시)도 바뀐 것으로 잡힌다.
 */
public record BriefMark(long at, List<String> prints) {

	/** 지문 하나의 길이(16진수 글자 수). 3바이트라 우연히 같을 확률은 1,600만분의 1이다. */
	static final int PRINT = 6;

	// 기준 값 형식의 판. 형식을 바꾸면 올려서 옛 값을 읽지 못한 것으로 친다
	private static final String VERSION = "g1";

	private static final Pattern FORMAT = Pattern.compile("^" + VERSION + "\\.([0-9a-z]{1,13})\\.((?:[0-9a-f]{" + PRINT + "})+)$");

	public BriefMark {
		prints = List.copyOf(prints);
	}

	/** 구역의 내용으로 지문을 만든다. */
	public static String print(String content) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash, 0, PRINT / 2);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** since로 돌려받을 한 줄. "g1.<시각 36진수>.<지문들>" 모양이다. */
	public String text() {
		return VERSION + "." + Long.toString(this.at, 36) + "." + String.join("", this.prints);
	}

	/** 읽지 못하면 null. 구역 수가 다르면(서버가 바뀌었으면) 읽지 못한 것으로 친다. */
	public static BriefMark parse(String text, int count) {
		Matcher matcher = FORMAT.matcher(text.trim());
		if (!matcher.matches() || matcher.group(2).length() != count * PRINT) {
			return null;
		}
		long at;
		try {
			at = Long.parseLong(matcher.group(1), 36);
		} catch (NumberFormatException e) {
			return null;
		}
		String all = matcher.group(2);
		String[] prints = new String[count];
		for (int i = 0; i < count; i++) {
			prints[i] = all.substring(i * PRINT, (i + 1) * PRINT);
		}
		return new BriefMark(at, List.of(prints));
	}

}
