package garlic;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;

import garlic.login.controller.Browser;
import garlic.login.service.SessionService;

public record TestTeam(Browser boss, Browser kim, Browser lee, Browser han) {

	public static final String OWNER_EMAIL = "boss@garlic.test";

	public static TestTeam make(int port, String key) throws Exception {
		Browser boss = signedIn(port, OWNER_EMAIL);
		HttpResponse<String> made = boss.post("/api/projects", Map.of("key", key, "label", key + " 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
		return new TestTeam(boss, join(port, boss, key, "kim@garlic.test", "member"),
				join(port, boss, key, "lee@garlic.test", "member"), join(port, boss, key, "han@garlic.test", "approver"));
	}

	public static Browser signedIn(int port, String email) throws Exception {
		Browser b = new Browser(port);
		HttpResponse<String> done = b.login(email);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(302);
		return b;
	}

	public static Browser join(int port, Browser owner, String key, String email, String role) throws Exception {
		HttpResponse<String> sent = owner.post("/api/projects/" + key + "/invites", Map.of("email", email, "role", role));
		assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
		String link = owner.json(sent).get("inviteUrl").asString();
		Browser b = new Browser(port);
		assertThat(b.get(Browser.path(link)).statusCode()).isEqualTo(303);
		assertThat(b.cookies).containsKey(SessionService.INVITE_COOKIE);
		assertThat(b.login(email, email.substring(0, email.indexOf('@')), true, "/invite").statusCode()).isEqualTo(302);
		HttpResponse<String> accepted = b.post("/api/invite/accept", null);
		assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
		return b;
	}

}
