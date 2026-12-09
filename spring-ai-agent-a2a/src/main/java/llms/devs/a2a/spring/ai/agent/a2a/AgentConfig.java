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
                .name("InputRequiredDemoAgent")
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

    //@Bean
    public AgentExecutor agentExecutor() {
        return new AgentExecutor() {
            @Override
            public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
                // 1. Initialize and begin operational state
                if (context.getTask() == null) {
                    emitter.submit();
                }
                emitter.startWork();

                // 2. Simulate streaming chunked output
                List<String> chunks = List.of("The ", "sun ", "is ", "shining ", "in Paris!");
                for (int i = 0; i < chunks.size(); i++) {
                    boolean isFirstChunk = (i == 0);
                    boolean isLastChunk = (i == chunks.size() - 1);

                    emitter.addArtifact(
                            List.of(new TextPart(chunks.get(i))),
                            "weather-stream-artifact",
                            "Weather Forecast",
                            null,
                            !isFirstChunk, // The first block must be false; subsequent blocks are true.
                            isLastChunk
                    );
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(e);
                    }
                }

                // 3. Mark the task as complete
                emitter.complete();
            }

            @Override
            public void cancel(RequestContext context, AgentEmitter emitter) throws A2AError {
                emitter.cancel();
            }
        };
    }
}

