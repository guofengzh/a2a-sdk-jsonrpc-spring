package llms.devs.a2a.spring.ai.agent.a2a;

import io.spring.streamsource.Source;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.*;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.*;
import org.springframework.ai.agent.a2a.client.A2AClientEvent;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.model.ModelEvent;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/**
 * Why This Matches Both Sides
 * - Client Input (Trip -> DataPart): PartialBuilderWithClient#inputType(Trip.class) uses defaultInputConverter,
 *   which converts non-String objects into a DataPart.
 * - Server Output (Itinerary -> Artifact(DataPart)): ConvertingAgentBuilder#defaultOutputConverter wraps Itinerary
 *   in an Artifact containing a single DataPart.
 * - Client Output (Artifact(DataPart) -> Itinerary): PartialBuilderWithInputType#defaultOutputElementConverter only
 *   supports TextPart -> String, so providing .outputConverter(Itinerary.class, ...) bridges DataPart#data() back
 *   into Itinerary using JsonMapper (tools.jackson.databind.json.JsonMapper).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class DomainObjectIntTest {

    @Value("${server.port}")
    private int port;

    @Test
    public void testSendMessage() throws Exception {

        A2ACardResolver resolver = A2ACardResolver.builder()
                .baseUrl("http://localhost:" + port)
                .httpClient(new JdkA2AHttpClient())
                .build();
        AgentCard card = resolver.getAgentCard();

        JsonMapper jsonMapper = new JsonMapper();

        // 1. Use .inputType(Trip.class) + .outputConverter(Itinerary.class, ...)
        Agent<Trip, Itinerary> agent = A2ARemoteAgent.builder(card)
                .inputType(Trip.class)
                .outputConverter(Itinerary.class, (artifacts, context) -> {
                    Artifact firstArtifact = artifacts.get(0);
                    Part<?> firstPart = firstArtifact.parts().get(0);
                    if (firstPart instanceof DataPart dataPart) {
                        return jsonMapper.convertValue(dataPart.data(), Itinerary.class);
                    }
                    throw new IllegalStateException(
                            "Expected DataPart in artifact, got: " + firstPart.getClass().getSimpleName());
                })
                .build();

        // 2. Pass Trip and receive Itinerary
        try (AgentRun<Itinerary> run = agent.run(new Trip("Paris", 3))) {
            Source<AgentEvent> events = run.events();

            while (events.receiveNext()) {
                AgentEvent event = events.next();

                switch (event) {
                    case A2AClientEvent a2aEvent -> {
                        System.out.println("[A2A @ " + a2aEvent.path() + "] " + a2aEvent);
                    }
                    case ModelEvent.ModelFrameEvent frameEvent -> {
                        if (frameEvent.frame() instanceof ChatModelFrame.TextDelta delta) {
                            System.out.print(delta.text());
                        } else if (frameEvent.frame() instanceof ChatModelFrame.TextComplete complete) {
                            System.out.println("\n[Complete]: " + complete.text());
                        }
                    }
                    case RunEvent.RunCompletedEvent completed -> {
                        Itinerary finalItinerary = (Itinerary) completed.result().output();
                        System.out.println("\nFinished: " + finalItinerary);
                    }
                    case RunEvent.RunInterruptedEvent interrupted -> {
                        System.out.println("\nRemote agent needs input: " + interrupted.payload());
                    }
                    default -> {
                        System.out.println("Unknown event: " + event);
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
            // 1. Instantiate your hard-coded agent
            Agent<Trip, Itinerary> plannerAgent = new HardcodedTripPlannerAgent();

            JsonMapper jsonMapper = new JsonMapper();

            Agent<List<Part<?>>, List<Artifact>> a2aAgent = ConvertingAgent.builder(plannerAgent)
                    .inputConverter((parts, context) -> {
                        Part<?> first = parts.get(0);
                        if (first instanceof TextPart textPart) {
                            // Convert plain text prompt (e.g., "Weather in Paris?") into Trip
                            return new Trip(textPart.text(), 3);
                        }
                        if (first instanceof DataPart dataPart) {
                            // Deserialize structured JSON payload into Trip
                            return jsonMapper.convertValue(dataPart.data(), Trip.class);
                        }
                        throw new IllegalArgumentException("Unsupported part: " + first.getClass().getSimpleName());
                    })
                    // Optional: defaultOutputConverter already turns Itinerary into a DataPart Artifact.
                    // Uncomment below if your client expects a String (TextPart) instead of Itinerary:
                    /*
                    .outputConverter((itinerary, context) -> List.of(
                        Artifact.builder()
                            .artifactId(java.util.UUID.randomUUID().toString())
                            .parts(new TextPart(itinerary.destination() + ": " + String.join(", ", itinerary.activities())))
                            .build()
                    ))
                    */
                    .build();

            AgentExecutor agentExecutor = new AgentExecutorAdapter(a2aAgent);
            return agentExecutor;
        }
    }
}
