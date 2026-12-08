package garlic.claim.tool;

import java.time.Clock;
import java.util.List;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimDto;
import garlic.claim.repository.ClaimRepository;
import garlic.claim.service.ClaimRules;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ReleaseAreaTool {

	private final ClaimRepository claims;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public ReleaseAreaTool(ClaimRepository claims, TransactionTemplate transaction, Clock clock) {
		this.claims = claims;
		this.transaction = transaction;
		this.clock = clock;
	}

	@McpTool(name = "release_area",
			description = "그 브랜치에서 내가 등록한 작업 중 표시를 푼다. 작업을 끝냈으면 이 도구 대신 log_work에 branch를 적는다. 기록이 같이 남는다. "
					+ "이 도구는 작업을 그만두거나 영역을 줄여 다시 등록할 때 쓴다. 푼 표시는 되살리지 못한다. 남의 표시는 풀지 못한다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult releaseArea(McpSyncRequestContext context,
			@McpToolParam(description = "표시를 등록할 때 적은 git 브랜치 이름") String branch) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> release(caller, Inputs.text(branch)));
	}

	private String release(Caller caller, String branch) {
		String project = caller.project();
		String owner = caller.member();
		ClaimRules.checkBranch(branch, "branch");
		long now = this.clock.millis();
		ClaimDto released = this.transaction.execute(tx -> {
			ClaimDto mine = this.claims.liveMine(project, owner, branch, now).orElseThrow(() -> {
				List<String> branches = this.claims.liveBranches(project, owner, now);
				return new Rejection("그 브랜치에 살아 있는 내 표시가 없다(" + branch + "). 이미 풀렸거나 만료됐을 수 있다.",
						branches.isEmpty() ? "풀 표시가 없으니 그대로 둔다."
								: "branch에 다음 중에서 적는다: " + String.join(", ", branches) + ".");
			});
			if (this.claims.release(project, mine.id(), owner, "manual", null, now) == 0) {
				throw new Rejection("그 사이 표시가 풀렸다(#" + mine.id() + ").", "풀 표시가 없으니 그대로 둔다.");
			}
			return mine;
		});
		return "푼 작업 중 표시: #" + released.id() + ". 풀린 영역: " + String.join(", ", released.areas()) + ".";
	}

}
