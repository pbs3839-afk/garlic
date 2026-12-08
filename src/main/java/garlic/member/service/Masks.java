package garlic.member.service;

final class Masks {

	private Masks() {
	}

	static String email(String email) {
		int at = email.indexOf('@');
		if (at <= 0) {
			return "***";
		}
		return email.charAt(0) + "*".repeat(Math.max(1, Math.min(at - 1, 8))) + email.substring(at);
	}

}
