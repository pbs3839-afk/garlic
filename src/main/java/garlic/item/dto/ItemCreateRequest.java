package garlic.item.dto;

import java.util.List;

public record ItemCreateRequest(String kind, String title, String summary, String body, String reason, List<String> roles) {
}
