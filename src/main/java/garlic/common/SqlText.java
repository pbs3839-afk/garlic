package garlic.common;

import java.util.Collections;

/** SQL 글을 만들 때 같이 쓰는 조각. 항목 목록(item.Browse)과 작업 기록 목록(worklog.LogBrowse)이 쓴다. */
public final class SqlText {

	/** 대소문자를 가리지 않고 적은 글자가 그대로 든 것을 찾는 LIKE. 값은 {@link #escapeLike}로 다듬어 넘긴다. */
	public static final String LIKE = " COLLATE utf8mb4_0900_ai_ci LIKE ? ESCAPE '!'";

	private SqlText() {
	}

	/** IN (...)에 넣을 물음표 count개. */
	public static String marks(int count) {
		return String.join(",", Collections.nCopies(count, "?"));
	}

	/** LIKE에서 %와 _를 글자 그대로 찾게 한다. 앞에 !를 붙인다. */
	public static String escapeLike(String text) {
		return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
	}

}
