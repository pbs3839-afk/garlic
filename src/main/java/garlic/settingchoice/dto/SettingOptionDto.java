package garlic.settingchoice.dto;

/** 승인된 세팅 하나의 쓰임. 줄이 없는 세팅은 필수다. */
public record SettingOptionDto(long itemId, String mode, Long groupId) {

	public boolean optional() {
		return SettingRules.OPTIONAL.equals(this.mode);
	}

}
