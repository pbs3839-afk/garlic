package garlic.item.service;

import garlic.common.Inputs;
import garlic.common.Rejection;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class ItemRules {

	public static final int TITLE_MAX = 120;

	public static final int SUMMARY_MAX = 300;

	/** 본문 길이 한도. DB 열(MEDIUMTEXT)에는 한도가 없어서 여기서 막는다(마이그레이션 0025가 CHECK를 지웠다). */
	public static final int BODY_MAX = 20_000;

	/** 이유 길이 한도. DB 열(TEXT)에는 글자 수 한도가 없어서 여기서 막는다. */
	public static final int REASON_MAX = 2_000;

	private static final int MAX_WORDS = 5;

	/** 길이를 보는 칸. */
	public enum Field {

		TITLE, SUMMARY, BODY, REASON

	}

	/** 길이가 틀린 칸과 지금 글자 수. */
	public record BadLength(Field field, int length) {
	}

	private ItemRules() {
	}

	/** 길이가 틀린 첫 칸을 찾는다. 모두 맞으면 비어 있다. 본문과 이유는 없어도 된다(null). */
	public static Optional<BadLength> badLength(String title, String summary, String body, String reason) {
		int titleLength = Inputs.length(title);
		if (titleLength < 1 || titleLength > TITLE_MAX) {
			return Optional.of(new BadLength(Field.TITLE, titleLength));
		}
		int summaryLength = Inputs.length(summary);
		if (summaryLength < 1 || summaryLength > SUMMARY_MAX) {
			return Optional.of(new BadLength(Field.SUMMARY, summaryLength));
		}
		int bodyLength = (body == null) ? 0 : Inputs.length(body);
		if (bodyLength > BODY_MAX) {
			return Optional.of(new BadLength(Field.BODY, bodyLength));
		}
		int reasonLength = (reason == null) ? 0 : Inputs.length(reason);
		if (reasonLength > REASON_MAX) {
			return Optional.of(new BadLength(Field.REASON, reasonLength));
		}
		return Optional.empty();
	}

	/**
	 * 제목과 요약의 길이를 본다.
	 *
	 * @throws Rejection 비었거나 한도를 넘었을 때
	 */
	public static void checkLengths(String title, String summary) {
		badLength(title, summary, null, null).ifPresent(bad -> {
			throw rejection(bad);
		});
	}

	/** 도구가 쓰는 길이 거절. 웹의 문장은 ItemService에 있다. */
	public static Rejection rejection(BadLength bad) {
		return switch (bad.field()) {
			case TITLE -> new Rejection("제목은 1~" + TITLE_MAX + "자예요(지금 " + bad.length() + "자).",
					"title을 한 문장으로 된 사실로 줄여 다시 불러 주세요.");
			case SUMMARY -> new Rejection("요약은 1~" + SUMMARY_MAX + "자예요(지금 " + bad.length() + "자).",
					"summary를 두 문장 이내로 줄이고 나머지는 body에 적어 다시 불러 주세요.");
			case BODY -> new Rejection("본문은 " + BODY_MAX + "자까지예요(지금 " + bad.length() + "자).",
					"body를 줄이고, 긴 내용은 저장소 문서에 두고 그 경로를 적어 다시 불러 주세요.");
			case REASON -> new Rejection("이유는 " + REASON_MAX + "자까지예요(지금 " + bad.length() + "자).",
					"reason에는 왜 이렇게 정했는지와 버린 대안만 줄여 적어 다시 불러 주세요.");
		};
	}

	/** 비슷한 항목을 찾을 낱말. 제목에서 두 글자 이상인 낱말을 겹치지 않게 앞에서부터 5개까지 고른다. */
	public static List<String> titleWords(String title) {
		List<String> words = new ArrayList<>();
		for (String word : title.split("[\\s\\p{Punct}]+")) {
			if (Inputs.length(word) >= 2 && !words.contains(word) && words.size() < MAX_WORDS) {
				words.add(word);
			}
		}
		return words;
	}

}
