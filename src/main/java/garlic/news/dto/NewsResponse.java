package garlic.news.dto;

import java.util.List;

/** seen은 now 바로 앞에 남은 소식의 번호들이다. 다음에 since와 같이 돌려받아 이미 알린 것을 거른다. 너무 많으면 null이다. */
public record NewsResponse(long now, List<String> lines, int more, List<String> seen) {
}
