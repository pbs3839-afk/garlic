package garlic.item.service;

import garlic.common.Inputs;
import garlic.common.Rejection;
import java.util.ArrayList;
import java.util.List;

public final class ItemRules {

	public static final int TITLE_MAX = 120;

	public static final int SUMMARY_MAX = 300;

	private static final int MAX_WORDS = 5;

	private ItemRules() {
	}

	public static void checkLengths(String title, String summary) {
		int titleLength = Inputs.length(title);
		if (titleLength < 1 || titleLength > TITLE_MAX) {
			throw new Rejection("제목은 1~" + TITLE_MAX + "자예요(지금 " + titleLength + "자).",
					"title을 한 문장으로 된 사실로 줄여 다시 불러 주세요.");
		}
		int summaryLength = Inputs.length(summary);
		if (summaryLength < 1 || summaryLength > SUMMARY_MAX) {
			throw new Rejection("요약은 1~" + SUMMARY_MAX + "자예요(지금 " + summaryLength + "자).",
					"summary를 두 문장 이내로 줄이고 나머지는 body에 적어 다시 불러 주세요.");
		}
	}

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
