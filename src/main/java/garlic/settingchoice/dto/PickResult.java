package garlic.settingchoice.dto;

import java.util.List;

/** 고르기나 풀기의 결과. released는 택1 묶음에서 같이 풀린 세팅의 번호다. */
public record PickResult(long itemId, String title, boolean picked, SettingGroupDto group, List<Long> released) {
}
