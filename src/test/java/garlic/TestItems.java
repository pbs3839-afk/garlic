package garlic;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 도구와 승인 API의 시험이 같이 쓰는 도우미. 프로젝트 만들기, add_item에 넣을 값, 사람이 한 것처럼 승인하기.
 */
public final class TestItems {

	private static final Pattern NEW_ITEM = Pattern.compile("넣은 항목: #(\\d+)");

	private TestItems() {
	}

	/** 프로젝트 game과 demo가 없으면 만든다. 역할과 종류는 기본 틀에서 복사한다. */
	public static void twoProjects(JdbcTemplate jdbc, DataSource dataSource) {
		if (jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = 'game'", Long.class) == 0) {
			TestDb.newProject(dataSource, "game", "게임 프로젝트");
			TestDb.newProject(dataSource, "demo", "다른 프로젝트");
		}
	}

	/** add_item에 넣을 값. 본문, 이유, 대신할 항목은 돌려받은 Map에 더 넣는다. */
	public static Map<String, Object> item(String title, String kind, String summary, String... roles) {
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("title", title);
		arguments.put("kind", kind);
		arguments.put("summary", summary);
		arguments.put("roles", List.of(roles));
		return arguments;
	}

	/** add_item이 넣은 항목의 번호. 거절됐으면 여기서 실패한다. */
	public static long added(ToolResult result) {
		assertThat(result.isError()).as(result.text()).isFalse();
		Matcher matcher = NEW_ITEM.matcher(result.text());
		assertThat(matcher.find()).as(result.text()).isTrue();
		return Long.parseLong(matcher.group(1));
	}

	/** 사람이 승인한 것처럼 DB에 직접 적는다. 승인 API를 거치지 않고 상태만 만들 때 쓴다. */
	public static void approve(JdbcTemplate jdbc, long id, String by) {
		long now = System.currentTimeMillis() + 5_000;
		jdbc.update("UPDATE items SET status='valid', approved_by=?, approved_at=?, updated_at=?, updated_by=?, "
				+ "updated_via='human' WHERE id=?", by, now, now, by, id);
	}

}
