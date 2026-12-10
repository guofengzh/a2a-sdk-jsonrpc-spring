package llms.devs.a2a.spring.ai.agent.a2a;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collections;
import java.util.List;

@Configuration
public class AgentConfig {
    @Value("${server.port}")
    private int port;

    @Bean
    public AgentCard agentCard() {
        return AgentCard.builder()
                .name("DemoAgent")
                .description("Deterministic multi-turn SSE demo agent")
                .url("http://localhost:8080")
                .supportedInterfaces(Collections.singletonList(
                        new AgentInterface(TransportProtocol.JSONRPC.asString(), "http://localhost:" + port)))
                .version("1.0.0")
                // Required for SSE streaming negotiation
                .capabilities(AgentCapabilities.builder()
                        .streaming(false)
                        .build())
                .defaultInputModes(List.of("text"))
                .defaultOutputModes(List.of("text"))
                .skills(List.of(AgentSkill.builder()
                        .id("greet-with-input")
                        .name("Personalized Greeting")
                        .description("Asks for your name before completing")
                        .tags(List.of("demo"))
                        .build()))
                .build();
    }
}

