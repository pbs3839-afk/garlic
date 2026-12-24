package garlic.project.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.Inputs;
import garlic.common.Secrets;
import garlic.login.dto.SignedIn;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.KindDto;
import garlic.project.dto.KindEditRequest;
import garlic.project.dto.PartPathDto;
import garlic.project.dto.ProjectChangeResponse;
import garlic.project.dto.ProjectDetailResponse;
import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectEditRequest;
import garlic.project.dto.ProjectPathsDto;
import garlic.project.dto.RoleDto;
import garlic.project.dto.RoleEditRequest;
import garlic.project.repository.ProjectRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 프로젝트 설정(이름, 파트, 분류, 저장소, 파트 경로)을 고치고 바꾼 이력을 준다. */
@Service
public class ProjectSettingsService {

	private static final Logger log = LoggerFactory.getLogger(ProjectSettingsService.class);

	static final int LABEL_MAX = 200;

	private static final Pattern LIST_KEY = Pattern.compile("^[a-z][a-z0-9_]{0,39}$");

	private static final Pattern PATH = Pattern.compile("^\\S{1,200}$");

	private static final Pattern USER_INFO = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*://[^/]*@");

	static final int REPOS_MAX = 10;

	static final int PART_PATHS_MAX = 50;

	private static final String CHANGED = "그 사이에 다른 사람이 설정을 바꿨어요. 다시 불러와서 고쳐 주세요.";

	private final SeatRepository people;

	private final ProjectRepository projects;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public ProjectSettingsService(SeatRepository people, ProjectRepository projects, TransactionTemplate transaction,
			Clock clock) {
		this.people = people;
		this.projects = projects;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 설정을 한 번에 저장한다. 바뀐 줄만 쓰고 이력에 남긴다.
	 *
	 * @param me 로그인한 사람. 주인이어야 한다
	 * @param key 프로젝트 키
	 * @param request 고친 설정과 화면이 읽은 updatedAt. 저장소와 파트 경로는 null이면 그대로 둔다
	 * @return 저장한 뒤의 프로젝트
	 * @throws ApiError 주인이 아니거나, 값이 틀렸거나, 있던 파트나 분류를 뺐거나, 읽은 뒤에 바뀌었을 때
	 */
	public ProjectDetailResponse save(SignedIn me, String key, ProjectEditRequest request) {
		if (request.updatedAt() == null) {
			throw ApiError.invalid("updatedAt이 없어요. 설정을 다시 불러온 뒤 저장해 주세요.");
		}
		// DB를 건드리기 전에 모든 값을 확인한다
		String label = label(request.label(), "프로젝트 이름");
		Map<String, RoleDto> roles = roles(request.roles());
		Map<String, KindDto> kinds = kinds(request.kinds());
		List<String> repos = (request.repos() == null) ? null : repos(request.repos());
		List<PartPathDto> partPaths = (request.partPaths() == null) ? null
				: partPaths(request.partPaths(), roles.values().stream().filter(RoleDto::active).map(RoleDto::key).collect(Collectors.toSet()));

		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			SeatDto owner = this.people.requireSeat(key, me).requireOwner();
			long updatedAt = this.projects.updatedAt(key);
			if (request.updatedAt() != updatedAt) {
				throw new ApiError(ErrorCode.CHANGED, CHANGED);
			}
			// 시계가 뒤로 가도 updatedAt은 늘 커지게 한다
			long now = Math.max(this.clock.millis(), updatedAt + 1);
			apply(key, label, roles, kinds, owner.name(), now);
			if (repos != null || partPaths != null) {
				ProjectPathsDto saved = this.projects.paths(key);
				ProjectPathsDto paths = new ProjectPathsDto(repos == null ? saved.repos() : repos,
						partPaths == null ? saved.partPaths() : partPaths);
				if (!paths.equals(saved)) {
					this.projects.setPaths(key, paths, owner.name(), now);
				}
			}
		});
		log.info("설정 바꿈: 프로젝트={} 바꾼 사람={}", key, me.userId());
		return ProjectService.detail(key, this.people.requireSeat(key, me), this.projects);
	}

	/**
	 * 설정을 바꾼 이력을 사람이 읽는 줄로 준다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @return 이력 줄
	 * @throws ApiError 이 프로젝트에 자리가 없을 때
	 */
	public List<ProjectChangeResponse> history(SignedIn me, String key) {
		this.people.requireSeat(key, me);
		ProjectDto project = this.projects.project(key).orElseThrow(SeatRepository::notFound);
		return SettingsHistory.lines(this.projects.history(key), project.createdAt());
	}

	/** 저장된 것과 견주어 바뀐 이름, 파트, 분류만 쓴다. 파트와 분류는 지울 수 없고 끌 수만 있다. */
	private void apply(String key, String label, Map<String, RoleDto> roles, Map<String, KindDto> kinds, String by,
			long now) {
		ProjectDto project = this.projects.project(key).orElseThrow(SeatRepository::notFound);
		Map<String, RoleDto> savedRoles = byKey(this.projects.roles(key), RoleDto::key);
		Map<String, KindDto> savedKinds = byKey(this.projects.kinds(key), KindDto::key);
		requireAll(savedRoles.keySet(), roles.keySet(), "파트");
		requireAll(savedKinds.keySet(), kinds.keySet(), "분류");

		if (!project.label().equals(label)) {
			this.projects.rename(key, label, by, now);
		}
		for (RoleDto role : roles.values()) {
			RoleDto saved = savedRoles.get(role.key());
			if (saved == null) {
				this.projects.addRole(key, role, by, now);
			}
			else if (!saved.equals(role)) {
				this.projects.changeRole(key, role, by, now);
			}
		}
		for (KindDto kind : kinds.values()) {
			KindDto saved = savedKinds.get(kind.key());
			if (saved == null) {
				this.projects.addKind(key, kind, by, now);
			}
			else if (!saved.equals(kind)) {
				this.projects.changeKind(key, kind, by, now);
			}
		}
	}

	private static Map<String, RoleDto> roles(List<RoleEditRequest> given) {
		Map<String, RoleDto> roles = new LinkedHashMap<>();
		for (RoleEditRequest row : rows(given, "파트")) {
			String key = key(row.key(), "파트", roles.keySet());
			roles.put(key, new RoleDto(key, label(row.label(), "파트 " + key + "의 이름"),
					flag(row.forAll(), "파트 " + key + "의 forAll"), flag(row.active(), "파트 " + key + "의 active"),
					flag(row.suggestSkills(), "파트 " + key + "의 suggestSkills")));
		}
		if (roles.values().stream().noneMatch(RoleDto::active)) {
			throw ApiError.invalid("켜 둔 파트가 하나도 없어요. 파트를 하나 이상 켜 주세요.");
		}
		return roles;
	}

	private static Map<String, KindDto> kinds(List<KindEditRequest> given) {
		Map<String, KindDto> kinds = new LinkedHashMap<>();
		for (KindEditRequest row : rows(given, "분류")) {
			String key = key(row.key(), "분류", kinds.keySet());
			kinds.put(key, new KindDto(key, label(row.label(), "분류 " + key + "의 이름"),
					flag(row.needsApproval(), "분류 " + key + "의 needsApproval"),
					flag(row.needsReason(), "분류 " + key + "의 needsReason"), flag(row.active(), "분류 " + key + "의 active")));
		}
		if (kinds.values().stream().noneMatch(KindDto::active)) {
			throw ApiError.invalid("켜 둔 분류가 하나도 없어요. 분류를 하나 이상 켜 주세요.");
		}
		return kinds;
	}

	private static List<String> repos(List<String> given) {
		if (given.size() > REPOS_MAX) {
			throw ApiError.invalid("저장소는 " + REPOS_MAX + "개까지 적어요.");
		}
		List<String> repos = new ArrayList<>();
		for (String row : given) {
			String repo = path(row, "저장소");
			if (repos.contains(repo)) {
				throw ApiError.invalid("저장소 " + repo + "가 두 번 있어요. 하나를 지워 주세요.");
			}
			repos.add(repo);
		}
		return List.copyOf(repos);
	}

	private static List<PartPathDto> partPaths(List<PartPathDto> given, Set<String> roleKeys) {
		if (given.size() > PART_PATHS_MAX) {
			throw ApiError.invalid("파트 경로는 " + PART_PATHS_MAX + "줄까지 적어요.");
		}
		List<PartPathDto> paths = new ArrayList<>();
		for (PartPathDto row : given) {
			if (row == null) {
				throw ApiError.invalid("파트 경로 목록에 빈 줄이 있어요. 설정을 다시 불러온 뒤 저장해 주세요.");
			}
			String path = path(row.path(), "파트 경로");
			String role = Inputs.text(row.role());
			if (!roleKeys.contains(role)) {
				throw ApiError.invalid("파트 경로 " + path + "의 파트(" + (role.isEmpty() ? "빈 값" : role) + ")가 이 프로젝트에 없거나 꺼져 있어요. 켜 둔 파트를 골라 주세요.");
			}
			if (paths.stream().anyMatch(p -> p.path().equals(path))) {
				throw ApiError.invalid("파트 경로 " + path + "가 두 번 있어요. 하나를 지워 주세요.");
			}
			paths.add(new PartPathDto(path, role));
		}
		return List.copyOf(paths);
	}

	private static String path(String given, String what) {
		String path = Inputs.text(given);
		if (!PATH.matcher(path).matches()) {
			throw ApiError.invalid(what + "(" + (path.isEmpty() ? "빈 값" : path) + ")는 띄어쓰기 없이 200자까지 적어 주세요. 예: github.com/team/game, web/");
		}
		if (Secrets.looksLikeSecret(path) || USER_INFO.matcher(path).find()) {
			throw ApiError.invalid(what + "에 비밀 값이나 계정이 들어 있는 것 같아요. github.com/team/game처럼 주소만 적어 주세요.");
		}
		return path;
	}

	private static <T> List<T> rows(List<T> given, String what) {
		if (given == null || given.isEmpty()) {
			throw ApiError.invalid(what + " 목록이 비었어요. 설정을 다시 불러온 뒤 저장해 주세요.");
		}
		if (given.contains(null)) {
			throw ApiError.invalid(what + " 목록에 빈 줄이 있어요. 설정을 다시 불러온 뒤 저장해 주세요.");
		}
		return given;
	}

	private static String key(String given, String what, Set<String> taken) {
		String key = Inputs.text(given);
		if (!LIST_KEY.matcher(key).matches()) {
			throw ApiError.invalid(what + " 키(" + (key.isEmpty() ? "빈 값" : key)
					+ ")는 쓸 수 없어요. 영어 소문자로 시작하고 소문자, 숫자, _만 써서 40자까지 적어 주세요.");
		}
		if (taken.contains(key)) {
			throw ApiError.invalid(what + " 키(" + key + ")가 두 번 있어요. 하나를 다른 키로 바꿔 주세요.");
		}
		return key;
	}

	private static String label(String given, String what) {
		String label = Inputs.text(given);
		if (label.isEmpty() || label.length() > LABEL_MAX) {
			throw ApiError.invalid(what + "이 비었거나 " + LABEL_MAX + "자를 넘어요. 1~" + LABEL_MAX + "자로 적어 주세요.");
		}
		if (Secrets.looksLikeSecret(label)) {
			throw ApiError.invalid(what + "에 비밀 값처럼 보이는 것이 있어요. 이름만 적어 주세요.");
		}
		return label;
	}

	private static boolean flag(Boolean given, String what) {
		if (given == null) {
			throw ApiError.invalid(what + " 값이 없어요. 설정을 다시 불러온 뒤 저장해 주세요.");
		}
		return given;
	}

	private static void requireAll(Set<String> saved, Set<String> given, String what) {
		Set<String> missing = new HashSet<>(saved);
		missing.removeAll(given);
		if (!missing.isEmpty()) {
			throw ApiError.invalid(what + "(" + String.join(", ", missing.stream().sorted().toList())
					+ ")를 지울 수 없어요. 지우지 말고 사용을 꺼 주세요.");
		}
	}

	private static <T> Map<String, T> byKey(List<T> rows, Function<T, String> key) {
		Map<String, T> map = new LinkedHashMap<>();
		rows.forEach(row -> map.put(key.apply(row), row));
		return map;
	}

}
