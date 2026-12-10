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
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;
import org.springframework.ai.agent.session.SessionFeature;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class InterruptionAndResumptionIntTest {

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

        RunIdentification runId = RunIdentification.random();
        boolean interrupted = false;
        Object promptPayload = null;

        try (AgentRun<String> run = agent.run("Weather in Paris?")) {
            Source<AgentEvent> events = run.events();

            while (events.receiveNext()) {
                AgentEvent event = events.next();

                switch (event) {
                    case A2AClientEvent a2aEvent ->
                            System.out.println("[Initial A2A Event] " + a2aEvent);

                    case RunEvent.RunInterruptedEvent interruptedEvent -> {
                        interrupted = true;
                        promptPayload = interruptedEvent.payload();
                        System.out.println("Remote server paused for input: " + promptPayload);
                    }

                    case RunEvent.RunCompletedEvent completed ->
                            System.out.println("Completed without interruption: " + completed.result().output());

                    default -> System.out.println("Unknown event: " + event);
                }
            }
        }

        // we have collected use's feed back
        if (interrupted) {
            // Collect human input based on promptPayload (e.g., "Yes, book the hotel")
            String userAnswer = "Yes, book the hotel";

            // Resume returns a new AgentRun<Itinerary> streaming the remainder of the A2A task
            try (AgentRun<String> resumedRun = agent.resumeRun(runId, userAnswer)) {
                Source<AgentEvent> resumedEvents = resumedRun.events();

                while (resumedEvents.receiveNext()) {
                    AgentEvent event = resumedEvents.next();

                    switch (event) {
                        case A2AClientEvent a2aEvent ->
                                System.out.println("[Resumed A2A Event] " + a2aEvent);

                        case RunEvent.RunCompletedEvent completed -> {
                            System.out.println("Final: " + completed.result().output());
                        }

                        case RunEvent.RunInterruptedEvent nextInterrupt -> {
                            // Handles multi-turn input-required loops if the server pauses again
                            System.out.println("Server needs more input: " + nextInterrupt.payload());
                        }

                        default -> {}
                    }
                }
            }
        }
    }

    public record Trip(String destination, int days) {}
    public record Itinerary(String destination, List<String> activities) {}

    public static class HardcodedTripPlannerAgent extends AbstractAgent<Trip, Itinerary> {

        public HardcodedTripPlannerAgent() {
            super("trip-planner", "Returns a sample itinerary for a given trip.",
                    new ParameterizedTypeReference<Trip>() {},
                    new ParameterizedTypeReference<Itinerary>() {},
                    Map.of(),
                    ExecutionPipeline.builder().build());
        }

        @Override
        protected Itinerary execute(Trip trip, ExecutionContext context) {
            return new Itinerary(
                    trip.destination(),
                    List.of(
                            "Day 1: Arrive in " + trip.destination() + " and explore downtown",
                            "Day " + trip.days() + ": Local food tour and departure"
                    )
            );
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
