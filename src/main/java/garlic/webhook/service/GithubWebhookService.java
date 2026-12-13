package garlic.webhook.service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import garlic.claim.repository.ClaimRepository;
import garlic.project.repository.ProjectRepository;
import garlic.task.service.DoneOnMerge;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** GitHub 웹훅을 받는다. 서명을 확인한 뒤의 일(머지로 끝내기)은 이 서비스에 더한다. */
@Service
public class GithubWebhookService {

	private static final Logger log = LoggerFactory.getLogger(GithubWebhookService.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	public enum Outcome {
		/** 웹훅을 켜지 않았거나 없는 프로젝트. */
		UNKNOWN,
		/** 서명이 없거나 틀렸다. */
		BAD_SIGNATURE,
		/** 받았다. */
		ACCEPTED
	}

	private final ProjectRepository projects;

	private final DoneOnMerge doneOnMerge;

	private final ClaimRepository claims;

	private final Clock clock;

	public GithubWebhookService(ProjectRepository projects, DoneOnMerge doneOnMerge, ClaimRepository claims, Clock clock) {
		this.projects = projects;
		this.doneOnMerge = doneOnMerge;
		this.claims = claims;
		this.clock = clock;
	}

	public Outcome receive(String project, String event, String signature, byte[] body) {
		Optional<String> secret = this.projects.webhookSecret(project);
		if (secret.isEmpty()) {
			return Outcome.UNKNOWN;
		}
		if (!GithubSignature.valid(secret.get(), body, signature)) {
			return Outcome.BAD_SIGNATURE;
		}
		if ("pull_request".equals(event)) {
			pullRequest(project, body);
		}
		return Outcome.ACCEPTED;
	}

	/** 머지로 닫힌 PR이면 그 PR이 적힌 맡은 일을 끝낸다. 다른 동작(열기, 머지 없이 닫기)은 넘긴다. */
	private void pullRequest(String project, byte[] body) {
		JsonNode root;
		try {
			root = JSON.readTree(body);
		}
		catch (JacksonException e) {
			log.warn("프로젝트 {}의 pull_request 웹훅 본문을 읽지 못했다", project);
			return;
		}
		JsonNode pr = root.path("pull_request");
		if (!"closed".equals(root.path("action").asString("")) || !pr.path("merged").asBoolean(false)) {
			return;
		}
		long number = pr.path("number").asLong(0);
		String repo = root.path("repository").path("full_name").asString("");
		if (number <= 0 || repo.isEmpty()) {
			return;
		}
		List<Long> done = this.doneOnMerge.finish(project, repo, number);
		// 머지된 브랜치는 더 고치지 않으니 그 브랜치의 작업 중 표시를 푼다. 다른 저장소의 같은 이름 브랜치도 풀린다.
		String branch = pr.path("head").path("ref").asString("");
		int released = branch.isEmpty() ? 0 : this.claims.releaseBranch(project, branch, DoneOnMerge.BY, this.clock.millis());
		log.info("프로젝트 {}에서 {} PR #{}이 머지되어 할 일 {}건을 끝내고 표시 {}개를 풀었다: {}", project, repo, number, done.size(),
				released, done);
	}

}
