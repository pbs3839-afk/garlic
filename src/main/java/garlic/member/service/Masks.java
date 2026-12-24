package garlic.member.service;

final class Masks {

	private Masks() {
	}

	/** 메일의 @ 앞을 첫 글자만 남기고 가린다. */
	static String email(String email) {
		int at = email.indexOf('@');
		if (at <= 0) {
			return "***";
		}
		return email.charAt(0) + "*".repeat(Math.max(1, Math.min(at - 1, 8))) + email.substring(at);
	}

}
