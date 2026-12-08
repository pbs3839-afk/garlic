package garlic.common;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import garlic.item.dto.ItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.dto.ItemLineDto;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;

/**
 * 도구가 돌려주는 글의 형식.
 */
public final class Replies {

	private Replies() {
	}

	/**
	 * 도구의 일을 돌리고 결과를 MCP 응답으로 바꾼다. 거절은 오류 표시와 함께 "거절: 이유. 고치는 방법." 으로 돌려준다.
	 * 서버 코드가 미리 걸러 내지 못하고 DB 규칙에 걸린 것도 같은 형식으로 알린다.
	 */
	public static CallToolResult run(Supplier<String> action) {
		try {
			return CallToolResult.builder().addTextContent(action.get()).isError(false).build();
		}
		catch (Rejection rejection) {
			return rejected(rejection);
		}
		catch (DataAccessException e) {
			String cause = NestedExceptionUtils.getMostSpecificCause(e).getMessage();
			return rejected(new Rejection("DB 규칙에 걸렸다(" + cause + ").", "입력을 고쳐 다시 부르고, 같은 일이 되풀이되면 사람에게 알린다."));
		}
	}

	private static CallToolResult rejected(Rejection rejection) {
		return CallToolResult.builder().addTextContent(rejection.getMessage()).isError(true).build();
	}

	/** 한 줄에 항목 하나. 번호, 종류, 상태, 제목, 요약. */
	public static String lines(List<ItemLineDto> lines) {
		return lines.stream()
			.map(line -> "#" + line.id() + " | " + line.kind() + " | " + line.status() + " | " + line.title() + " | "
					+ line.summary())
			.collect(Collectors.joining("\n"));
	}

	/** 항목 전체. */
	public static String item(ItemDto item) {
		StringBuilder text = new StringBuilder();
		text.append("#").append(item.id()).append(" | ").append(item.kind()).append(" | ")
			.append(status(item.status())).append("\n");
		text.append("제목: ").append(item.title()).append("\n");
		text.append("요약: ").append(item.summary()).append("\n");
		text.append("역할: ").append(String.join(", ", item.roles())).append("\n");
		if (item.reason() != null && !item.reason().isBlank()) {
			text.append("이유: ").append(item.reason()).append("\n");
		}
		text.append("만든 사람: ").append(item.author()).append(" (").append(item.via()).append("), ")
			.append(time(item.createdAt())).append("\n");
		if (item.approvedBy() != null) {
			text.append("승인: ").append(item.approvedBy()).append(", ").append(time(item.approvedAt())).append("\n");
		}
		if (item.replaces() != null) {
			text.append("대신하려는 항목: #").append(item.replaces()).append("\n");
		}
		if (item.replacedBy() != null) {
			text.append("이 항목을 대신하는 항목: #").append(item.replacedBy()).append("\n");
		}
		if (ItemStatus.REVIEW.equals(item.status())) {
			text.append("아직 따르지 않는다. 관련된 작업이면 사람에게 확인한다.\n");
		}
		if (ItemStatus.RETIRED.equals(item.status())) {
			text.append("폐기된 항목이다. 따르지 않는다.\n");
		}
		if (!item.body().isBlank()) {
			text.append("본문:\n").append(item.body()).append("\n");
		}
		return text.toString().stripTrailing();
	}

	public static String status(String status) {
		return switch (status) {
			case ItemStatus.VALID -> ItemStatus.VALID + "(유효)";
			case ItemStatus.REVIEW -> ItemStatus.REVIEW + "(검토 필요)";
			case ItemStatus.RETIRED -> ItemStatus.RETIRED + "(폐기)";
			default -> status;
		};
	}

	private static String time(long millis) {
		return Instant.ofEpochMilli(millis).truncatedTo(ChronoUnit.SECONDS).toString();
	}

}
