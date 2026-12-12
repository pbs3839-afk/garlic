package garlic.webhook.service;

import java.util.Optional;

import garlic.project.repository.ProjectRepository;

import org.springframework.stereotype.Service;

/** GitHub 웹훅을 받는다. 서명을 확인한 뒤의 일(머지로 끝내기)은 이 서비스에 더한다. */
@Service
public class GithubWebhookService {

	public enum Outcome {
		/** 웹훅을 켜지 않았거나 없는 프로젝트. */
		UNKNOWN,
		/** 서명이 없거나 틀렸다. */
		BAD_SIGNATURE,
		/** 받았다. */
		ACCEPTED
	}

	private final ProjectRepository projects;

	public GithubWebhookService(ProjectRepository projects) {
		this.projects = projects;
	}

	public Outcome receive(String project, String signature, byte[] body) {
		Optional<String> secret = this.projects.webhookSecret(project);
		if (secret.isEmpty()) {
			return Outcome.UNKNOWN;
		}
		if (!GithubSignature.valid(secret.get(), body, signature)) {
			return Outcome.BAD_SIGNATURE;
		}
		return Outcome.ACCEPTED;
	}

}
