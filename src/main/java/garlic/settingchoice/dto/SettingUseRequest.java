package garlic.settingchoice.dto;

/** 세팅을 필수로 둘지 선택으로 둘지. 선택이면 묶음 번호를 같이 적을 수 있다. */
public record SettingUseRequest(String mode, Long groupId) {
}
