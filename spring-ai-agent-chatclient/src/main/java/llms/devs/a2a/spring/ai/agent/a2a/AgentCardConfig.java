package llms.devs.a2a.spring.ai.agent.a2a;

import org.a2aproject.sdk.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collections;
import java.util.List;

@Configuration
public class AgentCardConfig {
    @Value("${server.port}")
    private int port;

    @Bean
    public AgentCard agentCard() {
        return AgentCard.builder()
                .name("Trip Planner Agent")
                .description("Plans travel itineraries from structured Trip requests.")
                .url("http://localhost:8080")
                .version("1.0.0")
                .supportedInterfaces(Collections.singletonList(
                        new AgentInterface(TransportProtocol.JSONRPC.asString(), "http://localhost:" + port)))
                .version("1.0.0")
                // Required for SSE streaming negotiation
                .capabilities(AgentCapabilities.builder()
                        .streaming(true)
                        .build())
                .defaultInputModes(List.of("application/json", "text/plain"))
                .defaultOutputModes(List.of("application/json"))
                .skills(List.of(AgentSkill.builder()
                        .id("plan-trip")
                        .name("Plan Trip")
                        .description("Generates an itinerary for a destination and duration")
                        .tags(List.of("Trip"))
                        .build()))
                .build();
    }
}

