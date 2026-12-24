package garlic.login.service;

/** 로그인을 맡는 바깥 서비스. 운영은 구글이고, 시험에서는 가짜로 바꾼다. */
public interface LoginProvider {

	/** 사람을 보낼 로그인 주소. */
	String authorizeUrl(String state, String nonce, String codeChallenge, String redirectUri);

	/** 돌아온 코드를 id_token으로 바꾼다. 못 바꾸면 {@link IdTokens.Refused}를 던진다. */
	String exchange(String code, String codeVerifier, String redirectUri);

	/** 이 제공자의 id_token을 확인하는 것. */
	IdTokens idTokens();

	/** 로그에 적는 이름. */
	String name();

}
