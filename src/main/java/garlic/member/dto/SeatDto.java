package garlic.member.dto;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.member.entity.SeatRole;

public record SeatDto(long id, String project, long userId, String name, String role, String status, long since) {

	public boolean active() {
		return "active".equals(this.status);
	}

	public boolean owner() {
		return active() && SeatRole.OWNER.equals(this.role);
	}

	public boolean approves() {
		return active() && (SeatRole.OWNER.equals(this.role) || SeatRole.APPROVER.equals(this.role));
	}

	public SeatDto requireOwner() {
		if (!owner()) {
			throw new ApiError(ErrorCode.OWNER_ONLY, "프로젝트 주인만 할 수 있는 일이에요. 주인에게 말해 주세요.");
		}
		return this;
	}

	public SeatDto requireApprover() {
		if (!approves()) {
			throw new ApiError(ErrorCode.APPROVER_ONLY,
					"팀원은 읽기만 할 수 있어요. 승인, 반려, 고치기, 강제 해제는 승인자나 주인에게 부탁해 주세요.");
		}
		return this;
	}

}
