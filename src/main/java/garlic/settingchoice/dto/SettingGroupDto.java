package garlic.settingchoice.dto;

/** 선택 세팅 묶음. pick은 one(하나만)이나 many(여러 개)다. */
public record SettingGroupDto(long id, String label, String pick) {

	public boolean one() {
		return SettingRules.ONE.equals(this.pick);
	}

}
