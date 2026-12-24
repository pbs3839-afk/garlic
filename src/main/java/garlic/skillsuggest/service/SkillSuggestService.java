package garlic.skillsuggest.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import garlic.common.DailyLimits;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Secrets;
import garlic.common.github.GithubFailure;
import garlic.common.github.GithubRateLimit;
import garlic.item.dto.NewItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.item.service.ItemRules;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.skillsuggest.dto.FoundSkills;
import garlic.skillsuggest.dto.RecommendRequest;
import garlic.skillsuggest.dto.Recommended;
import garlic.skillsuggest.dto.RepoInfo;
import garlic.skillsuggest.dto.SkillCandidate;
import garlic.skillsuggest.dto.SkillSource;
import garlic.skillsuggest.entity.SettingRecommendationEntity;
import garlic.skillsuggest.entity.SkillSearchEntity;
import garlic.skillsuggest.repository.SkillSuggestRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GitHub 스킬 추천(설계: 노션 "GitHub 스킬 추천과 켜고 끄기", 2026-12-09 승인).
 *
 * <p>찾기(find)는 GitHub 코드 검색으로 SKILL.md 후보를 거르고 목록만 준다. 바깥으로 나가는 검색어는 설정 저장소의 언어, 파트 키,
 * 에이전트가 준 영어 낱말뿐이고 skill_searches에 남긴다. 추천(recommend)은 커밋에 고정한 출처로 AI 세팅 항목을 늘 검토 대기로 넣는다.
 * 바깥 스킬의 본문은 항목에 붙이지 않는다.
 */
@Service
public class SkillSuggestService {

	public static final int WORDS_MAX = 3;

	public static final int CANDIDATES_MAX = 10;

	public static final int STARS_MIN = 20;

	public static final int SEARCHES_PER_DAY = 20;

	public static final int RECOMMENDATIONS_PER_DAY = 10;

	public static final int REASON_MAX = 1000;

	public static final int DESCRIPTION_MAX = 200;

	/** 검색 한 번에서 새로 읽는 저장소 수. 한 번의 찾기에 검색이 둘이면 둘 다 이만큼 읽는다. */
	private static final int REPO_LOOKUPS_MAX = 15;

	private static final int LANGUAGES_MAX = 3;

	/** 첫 검색의 후보가 이보다 적으면 첫 낱말 하나로 한 번 더 찾는다. */
	private static final int FEW = 3;

	private static final Duration FRESH = Duration.ofDays(365);

	private static final long DAY = Duration.ofDays(1).toMillis();

	private static final Pattern WORD = Pattern.compile("[A-Za-z0-9][A-Za-z0-9+#.-]{0,29}");

	private static final Pattern REPO_LINE = Pattern.compile(
			"(?:(?:https?://)?(?:www\\.)?github\\.com/|git@github\\.com:)([A-Za-z0-9_.-]{1,100})/([A-Za-z0-9_.-]{1,100}?)"
					+ "(?:\\.git)?(?:/.*)?",
			Pattern.CASE_INSENSITIVE);

	/** 바깥 글에서 지우는 글자. 모든 제어 문자(C1 포함), 형식 글자, 줄과 문단 나눔, 변형 선택자, 한글 채움 문자, 태그 모양 글자다. */
	private static final String INVISIBLE = "[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}\\x{FE00}-\\x{FE0F}\\x{E0100}-\\x{E01EF}"
			+ "\\x{115F}\\x{1160}\\x{3164}\\x{FFA0}<>`]";

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
		.withZone(ZoneId.of("Asia/Seoul"));

	private final SkillSuggestRepository suggest;

	private final SkillLookup github;

	private final ProjectRepository settings;

	private final ItemRepository items;

	private final SeatRepository people;

	private final TransactionTemplate transaction;

	private final DailyLimits limits;

	private final Clock clock;

	private final SkillFit fit;

	public SkillSuggestService(SkillSuggestRepository suggest, SkillLookup github, ProjectRepository settings,
			ItemRepository items, SeatRepository people, TransactionTemplate transaction, DailyLimits limits, Clock clock,
			SkillFit fit) {
		this.suggest = suggest;
		this.github = github;
		this.settings = settings;
		this.items = items;
		this.people = people;
		this.transaction = transaction;
		this.limits = limits;
		this.clock = clock;
		this.fit = fit;
	}

	/**
	 * GitHub에서 이 프로젝트에 맞을 만한 스킬 후보를 찾는다. 낱말이 없으면 설정 저장소의 언어와 파트 키로 찾는다.
	 *
	 * @param project 프로젝트 키
	 * @param person 부른 사람
	 * @param role 파트 키. 그 파트의 스킬 추천이 켜져 있어야 한다
	 * @param given 에이전트가 준 영어 낱말. 비어도 된다
	 * @return 맞는 순서로 놓은 후보와 보낸 검색어
	 * @throws Rejection 추천이 꺼져 있거나, 서버에 GitHub 토큰이 없거나, 하루 검색 한도에 닿았을 때
	 */
	public FoundSkills find(String project, String person, String role, List<String> given) {
		// 켜져 있는지, 토큰과 한도가 있는지 먼저 본다
		requireSwitch(project, role);
		requireGithub();
		List<String> words = words(project, given);
		if (searchesLeft(project) < 1) {
			throw searchLimit();
		}
		return github(() -> {
			// 낱말이 없으면 저장소 언어 하나와 파트 키로 검색어를 만든다
			List<String> languages = words.isEmpty() ? languages(project) : List.of();
			List<String> terms = new ArrayList<>(words);
			if (terms.isEmpty()) {
				languages.stream().findFirst().map(SkillSuggestService::term).filter(t -> !t.isEmpty()).ifPresent(terms::add);
				terms.add(term(role));
			}
			List<List<String>> sent = new ArrayList<>();
			Filter filter = new Filter(project);
			// GitHub에 보내기 전에 검색을 남겨 한도를 센다
			if (!reserveSearch(project, person, role, terms)) {
				throw searchLimit();
			}
			List<SkillCandidate> found = search(terms, sent, filter);
			// 후보가 적으면 첫 낱말 하나로 한 번 더 찾아 붙인다
			if (found.size() < FEW && terms.size() > 1 && !filter.limited
					&& reserveSearch(project, person, role, List.of(terms.get(0)))) {
				List<SkillCandidate> more = again(List.of(terms.get(0)), sent, filter);
				for (SkillCandidate candidate : more) {
					if (found.size() < CANDIDATES_MAX && found.stream().noneMatch(c -> c.source().equals(candidate.source()))) {
						found.add(candidate);
					}
				}
			}
			// 설명을 붙이고 이 프로젝트와 맞는 순서로 다시 놓는다
			List<SkillCandidate> described = found.stream().map(filter::described).toList();
			SkillFit.Ordered ordered = this.fit.order(project, role, terms, languages, described);
			return new FoundSkills(!words.isEmpty(), languages, sent, ordered.candidates(), ordered.byFit());
		});
	}

	/**
	 * 찾은 스킬 하나를 커밋에 고정해 AI 세팅 항목으로 올린다. 항목은 늘 검토 대기로 들어가고 바깥 스킬 본문은 붙이지 않는다.
	 *
	 * @param project 프로젝트 키
	 * @param person 부른 사람
	 * @param tool 부른 에이전트 도구 이름
	 * @param request 저장소, 경로, 제목, 요약, 추천 이유, 파트
	 * @return 만든 항목 번호, 분류, 커밋에 고정한 스킬 주소
	 * @throws Rejection 입력이 틀렸거나, 이미 추천한 스킬이거나, 저장소가 추천 조건에 맞지 않거나, 한도에 닿았을 때
	 */
	public Recommended recommend(String project, String person, String tool, RecommendRequest request) {
		// 입력을 확인한다
		String role = Inputs.text(request.role());
		requireSwitch(project, role);
		requireGithub();
		SkillSource source = SkillSource.parse(request.repo(), request.path())
			.orElseThrow(() -> new Rejection("repo나 path가 GitHub 스킬 파일 모양이 아니다.",
					"repo는 owner/name, path는 저장소 안에서 SKILL.md로 끝나는 경로로 적는다. find_skills가 준 값을 그대로 쓴다."));
		String title = HiddenLetters.text(request.title());
		String summary = HiddenLetters.text(request.summary());
		String reason = HiddenLetters.text(request.reason());
		ItemRules.checkLengths(title, summary);
		if (reason.isEmpty() || Inputs.length(reason) > REASON_MAX) {
			throw new Rejection("추천 이유는 1~" + REASON_MAX + "자다.", "reason에 이 팀의 일에 왜 맞는지 적어 다시 부른다.");
		}
		Secrets.checkNoSecrets(title, summary, reason, source.fullName(), source.path());
		List<String> roles = Inputs.roles(request.roles() == null || request.roles().isEmpty() ? List.of(role)
				: request.roles(), this.settings.roleKeys(project), "roles");
		// 올릴 분류와 중복을 확인한다
		String kind = this.suggest.settingKind(project)
			.orElseThrow(() -> new Rejection("이 프로젝트에 켜 둔 AI 세팅 분류가 없다.",
					"사람에게 알린다. 주인이 설정의 분류에서 AI 세팅 분류를 켠다."));
		Filter filter = new Filter(project);
		if (filter.known(source)) {
			throw new Rejection("이미 추천했거나 세팅에 적힌 스킬이다(" + source.fullName() + "/" + source.path() + ").",
					"같은 스킬은 다시 올리지 않는다. 반려된 것도 다시 추천하지 않는다.");
		}
		// 하루 추천 한도와 검색 한도를 센다
		long now = this.clock.millis();
		requireRecommendations(project, now);
		if (!reserveSearch(project, person, role, List.of("recommend", source.fullName()))) {
			throw searchLimit();
		}
		return github(() -> {
			// 공개 저장소이고 별 수와 최근 활동이 조건에 맞는지 본다
			RepoInfo repo = this.github.repo(source.owner(), source.repo())
				.filter(info -> !info.isPrivate())
				.orElseThrow(() -> new Rejection("GitHub에 없는 저장소다(" + source.fullName() + ").",
						"find_skills가 준 저장소만 추천한다."));
			List<String> problems = problems(repo, now);
			if (!problems.isEmpty()) {
				throw new Rejection("추천 조건에 맞지 않는 저장소다(" + String.join(", ", problems) + ").",
						"find_skills가 준 후보 가운데서 고른다.");
			}
			// 지금 커밋에 고정하고 그 커밋에 파일이 있는지 본다
			String commit = this.github.head(source.owner(), source.repo(), repo.defaultBranch())
				.orElseThrow(() -> new Rejection("저장소의 지금 커밋을 읽지 못했다.", "잠시 뒤 다시 부른다."));
			if (this.github.file(source, commit).isEmpty()) {
				throw new Rejection("그 커밋에 스킬 파일이 없다(" + source.path() + ").", "find_skills를 다시 불러 경로를 확인한다.");
			}
			// 검토 대기 항목으로 저장한다
			String body = body(source, commit, repo, role, now);
			long id = save(project, person, tool, role, kind, roles, source, commit, repo, title, summary, body, reason, now);
			return new Recommended(id, kind, source.url(commit));
		});
	}

	private long save(String project, String person, String tool, String role, String kind, List<String> roles,
			SkillSource source, String commit, RepoInfo repo, String title, String summary, String body, String reason,
			long now) {
		try {
			return this.transaction.execute(tx -> {
				this.people.lockProject(project);
				requireRecommendations(project, now);
				this.limits.forAgent(DailyLimits.Kind.ITEMS, since -> this.items.countCreatedSince(project, since));
				long id = this.items.insert(new NewItemDto(project, title, kind, ItemStatus.REVIEW, summary, body, reason,
						person, null, roles, now));
				this.suggest.saveRecommendation(
						new SettingRecommendationEntity(id, project, role, person, tool, source, commit, repo, now));
				return id;
			});
		}
		catch (DataIntegrityViolationException e) {
			throw new Rejection("같은 스킬이 방금 추천됐다(" + source.fullName() + "/" + source.path() + ").",
					"같은 스킬은 다시 올리지 않는다.");
		}
	}

	private void requireRecommendations(String project, long now) {
		if (this.suggest.recommendationsSince(project, now - DAY) >= RECOMMENDATIONS_PER_DAY) {
			throw new Rejection("이 프로젝트에서 최근 24시간의 추천이 하루 한도(" + RECOMMENDATIONS_PER_DAY + "개)에 닿았다.",
					"내일 다시 하고, 검토 대기의 추천을 사람이 먼저 보게 한다.");
		}
	}

	/**
	 * 프로젝트를 잠그고 하루 한도 안이면 GitHub에 보내기 전에 남긴다. 한도에 닿았으면 남기지 않고 false다. 검색은 검색어를, 추천은
	 * "recommend owner/repo"를 남겨 같은 한도를 쓴다. 거절된 추천도 GitHub를 부르므로 센다.
	 */
	private boolean reserveSearch(String project, String person, String role, List<String> terms) {
		return Boolean.TRUE.equals(this.transaction.execute(tx -> {
			this.people.lockProject(project);
			if (searchesLeft(project) < 1) {
				return false;
			}
			this.suggest.saveSearch(
					new SkillSearchEntity(project, role, person, String.join(" ", terms), this.clock.millis()));
			return true;
		}));
	}

	private List<SkillCandidate> search(List<String> terms, List<List<String>> sent, Filter filter) {
		long now = this.clock.millis();
		sent.add(List.copyOf(terms));
		List<SkillSource> hits = this.github.search(terms);
		List<SkillCandidate> found = new ArrayList<>();
		int lookups = 0;
		for (SkillSource source : hits) {
			if (filter.known(source)) {
				continue;
			}
			if (!filter.read(source)) {
				if (lookups >= REPO_LOOKUPS_MAX) {
					continue;
				}
				lookups++;
			}
			Optional<RepoInfo> repo = filter.repo(source);
			if (repo.isPresent() && problems(repo.get(), now).isEmpty()) {
				found.add(new SkillCandidate(source, repo.get(), "", ""));
			}
		}
		found.sort(Comparator.comparingInt((SkillCandidate c) -> c.repo().stars()).reversed());
		List<SkillCandidate> top = List.copyOf(found.subList(0, Math.min(CANDIDATES_MAX, found.size())));
		return new ArrayList<>(top);
	}

	/** 다시 찾기. 첫 검색으로 찾은 후보를 버리지 않으려고 GitHub가 실패하면 빈 목록이다. */
	private List<SkillCandidate> again(List<String> terms, List<List<String>> sent, Filter filter) {
		try {
			return search(terms, sent, filter);
		}
		catch (GithubRateLimit | GithubFailure e) {
			return List.of();
		}
	}

	private long searchesLeft(String project) {
		return SEARCHES_PER_DAY - this.suggest.searchesSince(project, this.clock.millis() - DAY);
	}

	private static Rejection searchLimit() {
		return new Rejection("이 프로젝트에서 최근 24시간의 GitHub 조회(검색과 추천)가 하루 한도(" + SEARCHES_PER_DAY + "번)에 닿았다.",
				"내일 다시 한다. 같은 검색을 되풀이하지 않는다.");
	}

	private List<String> problems(RepoInfo repo, long now) {
		List<String> problems = new ArrayList<>();
		if (repo.fork()) {
			problems.add("포크");
		}
		if (repo.archived()) {
			problems.add("보관됨");
		}
		if (repo.isPrivate()) {
			problems.add("비공개");
		}
		if (repo.stars() < STARS_MIN) {
			problems.add("별 " + repo.stars() + "개, " + STARS_MIN + "개 미만");
		}
		if (repo.pushedAt() < now - FRESH.toMillis()) {
			problems.add("1년 넘게 커밋 없음");
		}
		if (repo.license() == null || repo.license().isBlank()) {
			problems.add("라이선스 없음");
		}
		if (repo.defaultBranch() == null || repo.defaultBranch().isBlank()) {
			problems.add("기본 가지 없음");
		}
		return problems;
	}

	private void requireSwitch(String project, String role) {
		Optional<Boolean> on = role.isEmpty() ? Optional.empty() : this.suggest.suggests(project, role);
		if (on.isEmpty()) {
			throw new Rejection("이 프로젝트에 없거나 꺼 둔 파트다(" + (role.isEmpty() ? "빈 값" : role) + ").",
					"role에 내 역할의 영어 키를 적는다. 모르면 brief를 role 없이 불러 파트를 본다.");
		}
		if (!on.get()) {
			throw new Rejection("이 파트(" + role + ")는 스킬 추천을 꺼 뒀다.",
					"부르지 않는다. 사람이 원하면 프로젝트 주인이 설정의 파트 표에서 \"스킬 추천\"을 켠다.");
		}
	}

	private void requireGithub() {
		if (!this.github.ready()) {
			throw new Rejection("서버에 GitHub 토큰이 없어 찾지 못한다.",
					"사람에게 알린다. 서버를 맡은 사람이 서버 환경 변수 GARLIC_GITHUB_TOKEN을 넣는다.");
		}
	}

	private List<String> words(String project, List<String> given) {
		if (given == null) {
			return List.of();
		}
		Set<String> words = new LinkedHashSet<>();
		for (String raw : given) {
			String word = Inputs.text(raw);
			if (word.isEmpty()) {
				continue;
			}
			if (!WORD.matcher(word).matches()) {
				throw new Rejection("검색 낱말은 영어, 숫자, + # . - 만 쓴 30자까지의 낱말 하나다(" + word + ").",
						"기술 이름만 적는다. 예: playwright, spring. 프로젝트 이름, 사람 이름, 코드와 기록 내용은 넣지 않는다.");
			}
			if (word.equalsIgnoreCase(project) || Secrets.looksLikeSecret(word)) {
				throw new Rejection("이 낱말은 GitHub로 보내지 않는다(" + word + ").",
						"프로젝트 이름이나 비밀 값처럼 보이는 낱말을 빼고 기술 이름만 적는다.");
			}
			words.add(word.toLowerCase(Locale.ROOT));
		}
		if (words.size() > WORDS_MAX) {
			throw new Rejection("검색 낱말은 " + WORDS_MAX + "개까지다.", "가장 중요한 기술 이름 " + WORDS_MAX + "개만 남긴다.");
		}
		return List.copyOf(words);
	}

	/**
	 * 설정 "저장소"에 적힌 공개 GitHub 저장소의 언어를 많이 쓴 것부터 모은다. 언어를 읽은 저장소 3개까지 본다. 비공개이거나 읽지 못한
	 * 저장소는 건너뛰고 세지 않는다. 설정의 저장소는 10개까지라 GitHub 호출도 그만큼으로 묶인다.
	 */
	private List<String> languages(String project) {
		Map<String, Integer> rank = new HashMap<>();
		int repos = 0;
		for (String line : this.settings.paths(project).repos()) {
			Matcher matcher = REPO_LINE.matcher(line.strip());
			if (!matcher.matches() || matcher.group(1).matches("\\.+") || matcher.group(2).matches("\\.+")) {
				continue;
			}
			if (repos >= LANGUAGES_MAX) {
				break;
			}
			List<String> found;
			try {
				Optional<RepoInfo> repo = this.github.repo(matcher.group(1), matcher.group(2));
				if (repo.isEmpty() || repo.get().isPrivate()) {
					continue;
				}
				found = this.github.languages(matcher.group(1), matcher.group(2));
			}
			catch (GithubRateLimit e) {
				break;
			}
			catch (GithubFailure e) {
				continue;
			}
			repos++;
			for (int i = 0; i < found.size(); i++) {
				rank.merge(found.get(i), i, Math::min);
			}
		}
		return rank.entrySet()
			.stream()
			.sorted(Map.Entry.comparingByValue())
			.map(Map.Entry::getKey)
			.limit(LANGUAGES_MAX)
			.toList();
	}

	private String body(SkillSource source, String commit, RepoInfo repo, String role, long now) {
		return "출처: " + source.url(commit) + "\n"
				+ "고정한 커밋: " + commit + " (" + DATE.format(Instant.ofEpochMilli(now)) + "에 고정했어요)\n"
				+ "저장소: 별 " + repo.stars() + "개 · 라이선스 " + repo.license() + " · 마지막 커밋 "
				+ DATE.format(Instant.ofEpochMilli(repo.pushedAt())) + "\n"
				+ "찾은 방법: " + role + " 파트 에이전트가 find_skills로 찾아 recommend_setting으로 추천했어요.\n\n"
				+ "바깥 저장소의 글이에요. Garlic은 원문을 붙이지 않았어요. 승인하기 전에 출처의 원문을 읽어 주세요. "
				+ "승인하면 선택 세팅이 되고, 쓰고 싶은 팀원이 골라 써요.";
	}

	private static String term(String value) {
		return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_+#.-]", "");
	}

	/**
	 * SKILL.md 맨 위 --- 사이의 key: value를 읽는다. 들여 쓴 다음 줄과 닫히지 않은 따옴표의 다음 줄은 이어 붙인다(YAML의 &gt;, | 포함).
	 * 첫 단계 키만 본다.
	 */
	static Map<String, String> frontmatter(String text) {
		Map<String, String> found = new HashMap<>();
		String[] lines = text.replace("\r\n", "\n").split("\n", 60);
		if (lines.length == 0 || !lines[0].strip().equals("---")) {
			return found;
		}
		String key = null;
		StringBuilder value = new StringBuilder();
		for (int i = 1; i < lines.length && !lines[i].strip().equals("---"); i++) {
			String line = lines[i];
			int colon = line.indexOf(':');
			boolean top = !line.isEmpty() && !Character.isWhitespace(line.charAt(0)) && colon > 0;
			if (top && !openQuote(value)) {
				keep(found, key, value);
				key = line.substring(0, colon).strip();
				value.setLength(0);
				value.append(line.substring(colon + 1).strip());
			}
			else if (key != null) {
				value.append(' ').append(line.strip());
			}
		}
		keep(found, key, value);
		return found;
	}

	private static boolean openQuote(StringBuilder value) {
		String text = value.toString();
		char first = text.isEmpty() ? ' ' : text.charAt(0);
		return (first == '"' || first == '\'') && (text.length() < 2 || text.charAt(text.length() - 1) != first);
	}

	private static void keep(Map<String, String> found, String key, StringBuilder value) {
		if (key == null) {
			return;
		}
		String text = value.toString().strip();
		if (text.startsWith(">") || text.startsWith("|")) {
			text = text.replaceFirst("^[>|][-+]?", "").strip();
		}
		if (text.length() >= 2 && (text.startsWith("\"") && text.endsWith("\"") || text.startsWith("'") && text.endsWith("'"))) {
			text = text.substring(1, text.length() - 1);
		}
		found.putIfAbsent(key, text);
	}

	/** 바깥 글을 한 줄로 다듬어 자른다. 제어 문자와 꺾쇠를 지운다. */
	static String clean(String value, int max) {
		if (value == null) {
			return "";
		}
		String flat = value.replaceAll(INVISIBLE, " ").replaceAll("\\s+", " ").strip();
		if (flat.codePointCount(0, flat.length()) <= max) {
			return flat;
		}
		return flat.substring(0, flat.offsetByCodePoints(0, max - 1)) + "…";
	}

	private static <T> T github(Supplier<T> call) {
		try {
			return call.get();
		}
		catch (GithubRateLimit e) {
			throw new Rejection("GitHub 호출 한도에 걸렸다.", "잠시 뒤 한 번만 다시 부른다. 되풀이해 부르지 않는다.");
		}
		catch (GithubFailure e) {
			throw new Rejection(e.getMessage(), "잠시 뒤 다시 부른다. 계속 실패하면 사람에게 알린다.");
		}
	}

	/**
	 * 한 번의 찾기나 추천 안에서 이미 아는 출처와 읽은 저장소를 기억한다. 검색 뒤 저장소나 파일을 읽다가 GitHub 호출 한도에 걸리면
	 * 그 뒤로는 읽지 않고 읽지 못한 것으로 둔다. 이미 남긴 검색의 결과를 버리지 않으려는 것이다.
	 */
	private final class Filter {

		private boolean limited;

		private final Set<String> recommended;

		private final List<String> bodies;

		private final Map<String, Optional<RepoInfo>> repos = new HashMap<>();

		Filter(String project) {
			this.recommended = SkillSuggestService.this.suggest.recommendedSources(project);
			this.bodies = SkillSuggestService.this.suggest.settingBodies(project);
		}

		boolean known(SkillSource source) {
			return this.recommended.contains(source.fullName() + "/" + source.path())
					|| this.bodies.stream().anyMatch(source::mentionedIn);
		}

		boolean read(SkillSource source) {
			return this.repos.containsKey(source.fullName());
		}

		Optional<RepoInfo> repo(SkillSource source) {
			return this.repos.computeIfAbsent(source.fullName(),
					k -> quietly(() -> SkillSuggestService.this.github.repo(source.owner(), source.repo())));
		}

		/** 후보의 SKILL.md에서 name과 description만 읽어 다듬는다. 읽지 못하면 비운다. */
		SkillCandidate described(SkillCandidate candidate) {
			Optional<String> text = quietly(
					() -> SkillSuggestService.this.github.file(candidate.source(), candidate.repo().defaultBranch()));
			Map<String, String> front = text.map(SkillSuggestService::frontmatter).orElse(Map.of());
			return new SkillCandidate(candidate.source(), candidate.repo(), clean(front.get("name"), 60),
					clean(front.get("description"), DESCRIPTION_MAX));
		}

		private <T> Optional<T> quietly(Supplier<Optional<T>> read) {
			if (this.limited) {
				return Optional.empty();
			}
			try {
				return read.get();
			}
			catch (GithubRateLimit e) {
				this.limited = true;
				return Optional.empty();
			}
			catch (GithubFailure e) {
				return Optional.empty();
			}
		}

	}

}
