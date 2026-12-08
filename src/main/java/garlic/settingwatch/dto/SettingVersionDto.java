package garlic.settingwatch.dto;

public record SettingVersionDto(long itemId, String pinned, String latest, String notesUrl) {
}
