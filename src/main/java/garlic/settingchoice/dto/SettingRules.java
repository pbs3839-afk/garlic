package garlic.settingchoice.dto;

/** 세팅의 쓰임과 묶음 규칙에 DB가 받는 값. */
public final class SettingRules {

	public static final String REQUIRED = "required";

	public static final String OPTIONAL = "optional";

	public static final String ONE = "one";

	public static final String MANY = "many";

	public static final int LABEL_MAX = 60;

	private SettingRules() {
	}

}
