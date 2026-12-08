package garlic.item.dto;

import java.util.List;

public record SettingItemDto(long id, String kind, String title, String summary, String body, List<String> roles) {
}
