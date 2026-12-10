package llms.devs.a2a.spring.ai.agent.a2a;

import io.spring.streamsource.Source;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.*;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.*;
import org.springframework.ai.agent.a2a.client.A2AClientEvent;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.model.ModelEvent;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class RemoteAgentIntTest {

    @Value("${server.port}")
    private int port;

    @Test
    public void testSendMessage() throws Exception {

        A2ACardResolver resolver = A2ACardResolver.builder()
                .baseUrl("http://localhost:" + port)
                .httpClient(new JdkA2AHttpClient())
                .build();
        AgentCard card = resolver.getAgentCard();

        Agent<String, String> agent = A2ARemoteAgent.builder(card)
                .inputType(String.class)
                .outputConverter(String.class, (artifacts, ctx) -> artifacts.get(0).toString())
                .build();

        try (AgentRun<String> run = agent.run("Weather in Paris?")) {
            Source<AgentEvent> events = run.events();

            while (events.receiveNext()) {
                AgentEvent event = events.next();

                switch (event) {
                    // 1. Raw A2A protocol events from the remote server
                    case A2AClientEvent a2aEvent -> {
                        System.out.println("[A2A @ " + a2aEvent.path() + "] " + a2aEvent);
                    }

                    // 2. Model streaming deltas (e.g., if running in a graph with local agents)
                    case ModelEvent.ModelFrameEvent frameEvent -> {
                        if (frameEvent.frame() instanceof ChatModelFrame.TextDelta delta) {
                            System.out.print(delta.text());
                        } else if (frameEvent.frame() instanceof ChatModelFrame.TextComplete complete) {
                            System.out.println("\n[Complete]: " + complete.text());
                        }
                    }

                    // 3. Terminal run events
                    case RunEvent.RunCompletedEvent completed -> {
                        String finalItinerary = (String) completed.result().output();
                        System.out.println("\nFinished: " + finalItinerary);
                    }
                    case RunEvent.RunInterruptedEvent interrupted -> {
                        // Triggered if the remote A2A server transitions to input-required
                        System.out.println("\nRemote agent needs input: " + interrupted.payload());
                    }
                    default -> {
                        System.out.println("Unknown event: " + event);
                        // Other lifecycle events (NodeStartedEvent, MessageEvent, etc.)
                    }
                }
            }
        }
    }

    @TestConfiguration
    public static class AgentExecutorConfig {
        @Bean
        public AgentExecutor agentExecutor() {
            Agent<List<Part<?>>, List<Artifact>> agent = new AbstractAgent<List<Part<?>>, List<Artifact>>(
                    "name",
                    "description",
                    new ParameterizedTypeReference<List<Part<?>>>() {},
                    new ParameterizedTypeReference<List<Artifact>>() {},
                    Map.of(),
                    ExecutionPipeline.builder().build()) {
                @Override
                protected @NonNull List<Artifact> execute(@NonNull List<Part<?>> input, @NonNull ExecutionContext context) {
                    Artifact artifact1 = Artifact.builder()
                            .artifactId("artifactId-1")
                            .name("name-1")
                            .description("This is a test artifact1")
                            .parts(List.of(new TextPart("Hello, World!")))
                            .metadata(Map.of())
                            .build();
                    Artifact artifact2 = Artifact.builder()
                            .artifactId("artifactId-2")
                            .name("name-2")
                            .description("This is a test artifact2")
                            .parts(List.of(new TextPart("Hello, Universe!")))
                            .metadata(Map.of())
                            .build();
                    return List.of(artifact1, artifact2);
                }

            };
            return new AgentExecutorAdapter(agent);
        }
    }
}
