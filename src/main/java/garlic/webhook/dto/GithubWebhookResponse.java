package garlic.webhook.dto;

/** 설정 화면의 GitHub 웹훅 칸. secret은 주인에게만 보이고, 끈 프로젝트는 null이다. */
public record GithubWebhookResponse(String url, String secret) {
}
