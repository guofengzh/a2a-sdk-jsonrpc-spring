package llms.devs.a2a.extendedagentcard;

import org.a2aproject.sdk.server.multitenancy.AgentCardRouter;
import org.a2aproject.sdk.spec.AgentCard;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class A2AServerExtendedAgentCardRouterConfig {
    @Bean
    AgentCardRouter agentCardRouter(Map<String, AgentCard> agentCards) {
        final AgentCard publicAgentCard = agentCards.getOrDefault("publicAgentCard", agentCards.get("agentCard"));
        final AgentCard extendedCard = agentCards.get("extendedAgentCard");
        return new AgentCardRouter() {
            @Override
            public @Nullable AgentCard resolveExtendedCard(@Nullable String tenant) {
                return extendedCard;
            }

            @Override
            public @Nullable AgentCard resolvePublicCard(@Nullable String tenant) {
                return publicAgentCard;
            }
        };
    }
}
