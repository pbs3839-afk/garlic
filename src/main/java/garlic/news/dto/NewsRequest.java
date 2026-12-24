package garlic.news.dto;

import java.util.List;

/** since와 seen은 앞 답의 now와 seen이다. 옛 훅은 seen을 보내지 않는다. */
public record NewsRequest(Long since, List<String> seen) {
}
