package garlic.news.dto;

import java.util.List;

public record NewsResponse(long now, List<String> lines, int more) {
}
