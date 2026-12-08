package garlic.item.dto;

import java.util.List;

public record ReviewEditRequest(String title, String summary, List<String> roles, Long updatedAt) {
}
