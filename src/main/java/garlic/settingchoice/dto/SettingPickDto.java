package garlic.settingchoice.dto;

/** 누가 어느 선택 세팅을 골랐는지. */
public record SettingPickDto(long itemId, String person) {
}
