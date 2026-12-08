package garlic.agentlogin.entity;

import java.util.Arrays;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import garlic.agentlogin.dto.AgentClientDto;

@Entity
@Table(name = "agent_clients")
public class AgentClientEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "client_id", nullable = false, updatable = false)
	private String clientId;

	@Column(nullable = false, updatable = false)
	private String name;

	@Column(name = "redirect_uris", nullable = false, updatable = false)
	private String redirectUris;

	@Column(nullable = false, updatable = false)
	private String source;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "last_used_at", nullable = false)
	private long lastUsedAt;

	protected AgentClientEntity() {
	}

	public AgentClientEntity(String clientId, String name, List<String> redirectUris, String source, long now) {
		this.clientId = clientId;
		this.name = name;
		this.redirectUris = String.join("\n", redirectUris);
		this.source = source;
		this.createdAt = now;
		this.lastUsedAt = now;
	}

	public AgentClientDto toClient() {
		return new AgentClientDto(this.clientId, this.name, Arrays.asList(this.redirectUris.split("\n")),
				this.createdAt, this.lastUsedAt);
	}

}
