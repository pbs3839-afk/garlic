package garlic.settingchoice.dto;

import java.util.List;

/**
 * 세팅·스킬 화면이 받는 쓰임과 고른 것. options에 없는 세팅은 필수다.
 * picks(누가 무엇을 골랐는지)는 승인자와 주인에게만 채운다.
 */
public record SettingChoicesResponse(List<SettingGroupDto> groups, List<SettingOptionDto> options, List<Long> mine,
		List<SettingPickDto> picks, boolean canManage) {
}
