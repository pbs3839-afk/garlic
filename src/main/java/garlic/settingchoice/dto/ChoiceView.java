package garlic.settingchoice.dto;

import java.util.Map;
import java.util.Set;

/** list_settings가 세팅을 구역으로 나눌 때 쓰는 값. 한 사람 기준이다. */
public record ChoiceView(Map<Long, SettingOptionDto> options, Map<Long, SettingGroupDto> groups, Set<Long> mine) {

	public boolean optional(long itemId) {
		SettingOptionDto option = this.options.get(itemId);
		return option != null && option.optional();
	}

	public SettingGroupDto groupOf(long itemId) {
		SettingOptionDto option = this.options.get(itemId);
		return option == null || option.groupId() == null ? null : this.groups.get(option.groupId());
	}

}
