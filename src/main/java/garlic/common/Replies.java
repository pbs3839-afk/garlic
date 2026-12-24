package garlic.common;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import garlic.item.dto.ItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.dto.ItemLineDto;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * 도구가 돌려주는 글의 형식.
 */
public final class Replies {

	private static final Logger log = LoggerFactory.getLogger(Replies.class);

	private Replies() {
	}

	/**
	 * 도구의 일을 돌리고 결과를 MCP 응답으로 바꾼다. 거절은 오류 표시와 함께 "거절: 이유. 고치는 방법." 으로 돌려준다.
	 * 서버 코드가 미리 걸러 내지 못하고 DB 규칙에 걸린 것도 같은 형식으로 알린다. DB가 준 글은 값과 규칙 이름이 들어 있어서
	 * 에이전트에게 보내지 않고 서버 로그에만 남긴다. 미리 생각하지 못한 예외도 같다. 여기서 잡지 않으면 MCP 라이브러리가 예외 글을
	 * 그대로 답으로 보내고 로그에는 아무것도 남기지 않는다.
	 */
	public static CallToolResult run(Supplier<String> action) {
		try {
			return CallToolResult.builder().addTextContent(action.get()).isError(false).build();
		}
		catch (Rejection rejection) {
			return rejected(rejection);
		}
		catch (DataAccessException e) {
			log.warn("도구에서 DB 오류: {}", NestedExceptionUtils.getMostSpecificCause(e).toString());
			return rejected(dataRejection(e));
		}
		catch (CannotCreateTransactionException e) {
			// 연결 풀이 바닥났거나 DB에 닿지 못한 것이다. 아직 아무것도 쓰지 않았다
			log.error("도구에서 트랜잭션을 열지 못함: {}", NestedExceptionUtils.getMostSpecificCause(e).toString());
			return rejected(new Rejection("DB에 연결하지 못했다.", "잠시 뒤 같은 값으로 다시 부르고, 같은 일이 되풀이되면 사람에게 알린다."));
		}
		catch (RuntimeException e) {
			log.error("도구에서 예상하지 못한 오류", e);
			return rejected(new Rejection("서버에서 예상하지 못한 문제가 생겼다.",
					"저장됐는지 먼저 확인하고, 같은 일이 되풀이되면 사람에게 알린다."));
		}
	}

	/** DB 오류를 종류별로 정해 둔 짧은 거절로 바꾼다. 잠금을 기다리다 끝난 것처럼 잠깐의 일은 다시 부르면 된다. */
	static Rejection dataRejection(DataAccessException e) {
		if (e instanceof TransientDataAccessException) {
			return new Rejection("다른 요청과 겹쳐 DB가 잠시 받지 못했다.", "잠시 뒤 같은 값으로 다시 부른다.");
		}
		if (e instanceof DuplicateKeyException) {
			return new Rejection("같은 값이 이미 있어 DB가 받지 않았다.", "이미 있는 것을 확인하고 다른 값으로 다시 부른다.");
		}
		if (NestedExceptionUtils.getMostSpecificCause(e) instanceof SQLException sql
				&& (sql.getErrorCode() == 1406 || "22001".equals(sql.getSQLState()))) {
			return new Rejection("값이 DB에 넣을 수 있는 길이보다 길다.", "글을 줄여 다시 부른다.");
		}
		if (e instanceof DataIntegrityViolationException) {
			return new Rejection("DB 규칙에 걸렸다.", "입력을 고쳐 다시 부르고, 같은 일이 되풀이되면 사람에게 알린다.");
		}
		return new Rejection("DB에서 문제가 생겼다.", "같은 일이 되풀이되면 사람에게 알린다.");
	}

	private static CallToolResult rejected(Rejection rejection) {
		return CallToolResult.builder().addTextContent(rejection.getMessage()).isError(true).build();
	}

	/** 한 줄에 항목 하나. 번호, 종류, 상태, 제목, 요약. */
	public static String lines(List<ItemLineDto> lines) {
		return lines.stream()
			.map(line -> "#" + line.id() + " | " + line.kind() + " | " + line.status() + " | " + Inputs.oneLine(line.title())
					+ " | " + Inputs.oneLine(line.summary()))
			.collect(Collectors.joining("\n"));
	}

	/** 항목 전체. */
	public static String item(ItemDto item) {
		StringBuilder text = new StringBuilder();
		text.append("#").append(item.id()).append(" | ").append(item.kind()).append(" | ")
			.append(status(item.status())).append("\n");
		text.append("제목: ").append(Inputs.oneLine(item.title())).append("\n");
		text.append("요약: ").append(Inputs.oneLine(item.summary())).append("\n");
		text.append("역할: ").append(String.join(", ", item.roles())).append("\n");
		if (item.reason() != null && !item.reason().isBlank()) {
			text.append("이유: ").append(Inputs.quoted(item.reason())).append("\n");
		}
		text.append("만든 사람: ").append(item.author()).append(" (").append(item.via()).append("), ")
			.append(time(item.createdAt())).append("\n");
		if (item.approvedBy() != null) {
			text.append("승인: ").append(item.approvedBy()).append(", ").append(time(item.approvedAt())).append("\n");
		}
		if (item.guard() != null) {
			text.append("지키는 검사: ").append(item.guard().kind()).append(" ").append(Inputs.oneLine(item.guard().check()))
				.append(item.approvedBy() == null ? " (제안, 승인 전)" : "").append("\n");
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
