package garlic.item.dto;

import garlic.settingchoice.dto.SettingUseRequest;

/** 승인할 때 보낸다. setting은 AI 세팅을 승인할 때만 적는다. 비우면 필수이고, 바꾸려던 세팅이 있으면 그 쓰임을 이어받는다. */
public record ReviewApproveRequest(Long updatedAt, SettingUseRequest setting) {
}
