package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.Test;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;

class RepliesTest {

	private static final String RAW = "Duplicate entry 'secret-value' for key 'uq_items_title'";

	@Test
	void 잠금을_기다리다_끝난_것은_잠시_뒤_다시_부르라고_한다() {
		assertThat(text(new CannotAcquireLockException("Lock wait timeout exceeded", new SQLException(RAW))))
			.contains("잠시 뒤 같은 값으로 다시 부른다");
		assertThat(text(new PessimisticLockingFailureException("Deadlock found"))).contains("잠시 뒤");
		assertThat(text(new QueryTimeoutException("timeout"))).contains("잠시 뒤");
	}

	@Test
	void DB가_준_글은_에이전트에게_보내지_않고_종류만_알린다() {
		String duplicate = text(new DuplicateKeyException("x", new SQLException(RAW, "23000", 1062)));
		assertThat(duplicate).contains("같은 값이 이미 있어").doesNotContain("secret-value").doesNotContain("uq_items");

		String tooLong = text(new DataIntegrityViolationException("x",
				new SQLException("Data too long for column 'title' at row 1", "22001", 1406)));
		assertThat(tooLong).contains("길이보다 길다").doesNotContain("title");

		String check = text(new DataIntegrityViolationException("x",
				new SQLException("Check constraint 'ck_items_kind' is violated.", "HY000", 3819)));
		assertThat(check).contains("DB 규칙에 걸렸다").doesNotContain("ck_items_kind");
	}

	private static String text(RuntimeException thrown) {
		CallToolResult result = Replies.run(() -> {
			throw thrown;
		});
		assertThat(result.isError()).isTrue();
		return ((TextContent) result.content().get(0)).text();
	}

}
