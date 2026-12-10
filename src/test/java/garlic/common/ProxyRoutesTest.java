package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class ProxyRoutesTest {

	private static final Path ROUTES = Path.of("deploy", "nginx", "templates", "routes.conf.template");

	private record Location(Pattern path, String body) {

		boolean screen() {
			return this.body.contains("try_files /service.html");
		}

		String redirect(String uri) {
			Matcher target = Pattern.compile("return 301 (\\S+);").matcher(this.body);
			if (!target.find()) {
				return null;
			}
			Matcher matched = this.path.matcher(uri);
			return matched.matches() ? target.group(1).replace("$1", matched.group(1)) : null;
		}

	}

	@Test
	void 화면_주소는_화면_파일로_받고_서버_주소는_서버로_넘긴다() throws IOException {
		List<Location> locations = locations();
		List<Pattern> screens = locations.stream().filter(Location::screen).map(Location::path).toList();
		assertThat(screens).hasSize(2);

		for (String path : List.of("/login", "/start", "/new", "/projects", "/invite", "/connect-agent", "/p/game",
				"/p/game/", "/p/login13/tasks", "/p/login13/connect", "/p/game/settings/", "/p/game/review")) {
			assertThat(screens).as(path).anyMatch(rule -> rule.matcher(path).matches());
		}
		for (String path : List.of("/p/game/mcp", "/p/game/admin/api/session", "/p/game/claims/check", "/p/GAME",
				"/p/GAME/admin", "/p/game/tasks/1", "/api/me", "/invite/abc", "/auth/google", "/oauth/token",
				"/.well-known/oauth-authorization-server", "/healthz", "/loginx", "/", "/privacy")) {
			assertThat(locations).as(path).noneMatch(location -> location.path().matcher(path).matches());
		}
	}

	@Test
	void 옛_승인_페이지_주소는_그_프로젝트의_검토_화면으로_넘긴다() throws IOException {
		List<Location> locations = locations();
		List<Location> redirects = locations.stream().filter(location -> location.body().contains("return 301")).toList();
		assertThat(redirects).hasSize(1);
		Location admin = redirects.get(0);
		List<Pattern> screens = locations.stream().filter(Location::screen).map(Location::path).toList();

		for (String key : List.of("game", "a_b-1")) {
			for (String path : List.of("/p/" + key + "/admin", "/p/" + key + "/admin/")) {
				String target = admin.redirect(path);
				assertThat(target).as(path).isEqualTo("/p/" + key + "/review");
				assertThat(screens).as(target).anyMatch(rule -> rule.matcher(target).matches());
			}
		}
		for (String path : List.of("/p/GAME/admin", "/p/game/admin/api/session", "/p/game/administer")) {
			assertThat(admin.redirect(path)).as(path).isNull();
		}
		assertThat(admin.body()).contains("include /etc/nginx/conf.d/headers.conf;");
	}

	@Test
	void 첫_화면과_방침은_미리_그린_파일로_받는다() throws IOException {
		Map<String, String> exact = exactLocations();
		assertThat(exact.get("/")).contains("try_files /landing.html =404;", "include /etc/nginx/conf.d/headers.conf;",
				"https://${GARLIC_DOMAIN}");
		assertThat(exact.get("/privacy")).contains("try_files /privacy.html =404;", "include /etc/nginx/conf.d/headers.conf;",
				"https://${GARLIC_DOMAIN}");
	}

	@Test
	void 검색_로봇에는_로그인_뒤_화면과_서버_주소를_막고_사이트맵을_도메인으로_알린다() throws IOException {
		Map<String, String> exact = exactLocations();
		String robots = exact.get("/robots.txt");
		for (String path : List.of("/p/", "/api/", "/auth/", "/oauth/", "/.well-known/", "/invite", "/projects", "/new", "/start",
				"/connect-agent", "/preview/")) {
			assertThat(robots).contains("\nDisallow: " + path + "\n");
		}
		assertThat(robots).doesNotContain("Disallow: /\n", "Disallow: /login", "Disallow: /privacy", "Disallow: /admin-app")
			.contains("\nSitemap: https://${GARLIC_DOMAIN}/sitemap.xml\n", "include /etc/nginx/conf.d/headers.conf;");

		String sitemap = exact.get("/sitemap.xml");
		assertThat(Pattern.compile("<loc>([^<]*)</loc>").matcher(sitemap).results().map(r -> r.group(1)))
			.containsExactly("https://${GARLIC_DOMAIN}/", "https://${GARLIC_DOMAIN}/privacy");
		assertThat(sitemap).contains("include /etc/nginx/conf.d/headers.conf;");
	}

	@Test
	void 서버로_넘길_때_보낸_사람_주소를_nginx가_본_주소로_덮어쓴다() throws IOException {
		String text = Files.readString(ROUTES, StandardCharsets.UTF_8);
		assertThat(text).contains("proxy_set_header X-Forwarded-For $remote_addr;")
			.doesNotContain("$proxy_add_x_forwarded_for")
			.contains("proxy_set_header Host $host;");
	}

	private static Map<String, String> exactLocations() throws IOException {
		String text = Files.readString(ROUTES, StandardCharsets.UTF_8);
		Matcher m = Pattern.compile("^location = (\\S+) \\{\\n(.*?)^\\}", Pattern.MULTILINE | Pattern.DOTALL).matcher(text);
		return m.results().collect(Collectors.toMap(r -> r.group(1), r -> r.group(2)));
	}

	private static List<Location> locations() throws IOException {
		String text = Files.readString(ROUTES, StandardCharsets.UTF_8);
		Matcher m = Pattern.compile("^location ~ \"?([^\"\\s]+)\"? \\{\\n(.*?)^\\}", Pattern.MULTILINE | Pattern.DOTALL)
			.matcher(text);
		return m.results().map(r -> new Location(Pattern.compile(r.group(1)), r.group(2))).toList();
	}

}
