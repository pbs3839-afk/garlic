package garlic.project.entity;

import java.io.Serializable;
import java.util.Objects;

public class SettingKey implements Serializable {

	private String project;

	private String code;

	public SettingKey() {
	}

	SettingKey(String project, String code) {
		this.project = project;
		this.code = code;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof SettingKey key && Objects.equals(this.project, key.project)
				&& Objects.equals(this.code, key.code);
	}

	@Override
	public int hashCode() {
		return Objects.hash(this.project, this.code);
	}

}
