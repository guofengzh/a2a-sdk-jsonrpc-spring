package llms.devs.a2a.server.jsonrpc.controller;

import org.a2aproject.sdk.server.multitenancy.AgentCardRouter;
import org.a2aproject.sdk.spec.AgentCard;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AgentCardController {

	private final AgentCardRouter agentCardRouter;

	public AgentCardController(AgentCardRouter agentCardRouter) {
		this.agentCardRouter = agentCardRouter;
	}

	@GetMapping(
			path = {"/.well-known/agent-card.json", "/{tenant}/.well-known/agent-card.json"},
			produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<AgentCard> getAgentCard(@PathVariable(required = false) String tenant) {
		AgentCard card = this.agentCardRouter.resolvePublicCard(tenant);
		return (card != null) ? ResponseEntity.ok(card) : ResponseEntity.notFound().build();
	}
}
