package garlic.worklog.dto;

import garlic.item.dto.GuardDto;

/** 최근에 같은 지적을 여러 번 받은 지켜야 할 것. guard가 null이면 검사로 바꾸자고, 있으면 검사가 도는지 보자고 알린다. */
public record SlippedRuleDto(long id, String title, GuardDto guard, int slips) {
}
