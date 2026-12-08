package garlic.agentlogin.dto;

import java.util.Optional;

public record TakenCodeDto(Optional<IssuedCodeDto> code, Optional<Long> reusedLoginId) {
}
