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


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class DomainObjectInterruptionResumptionIntTest {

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
        Agent<Trip, Itinerary> remoteAgent = A2ARemoteAgent.builder(card)
                .inputType(Trip.class)
                .outputConverter(Itinerary.class, (artifacts, ctx) ->
                        jsonMapper.convertValue(((DataPart) artifacts.get(0).parts().get(0)).data(), Itinerary.class))
                .enable(new CheckpointFeature(new InMemoryCheckpointStore()))
                .build();

        // 2. Pass Trip and receive Itinerary
        try (AgentRun<Itinerary> run = remoteAgent.run(new Trip("Paris", 3))) {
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
                    new ParameterizedTypeReference<Trip>() {
                    },
                    new ParameterizedTypeReference<Itinerary>() {
                    },
                    Map.of(),
                    ExecutionPipeline.builder().build());
        }

        @Override
        protected @NonNull Itinerary execute(@NonNull Trip trip, ExecutionContext context) {
            context.saveResumeState(trip);
            throw new InteractionRequiredException(new HotelApprovalRequest("Grand Hotel", 250));
        }

        @Override
        protected @NonNull Itinerary resume(ExecutionContext context) {
            Trip trip = context.restoreResumeState(Trip.class);
            HotelApprovalResponse decision = context.consumeResumeValue(new ParameterizedTypeReference<>() {});
            return new Itinerary(trip.destination(), List.of("Hotel confirmed: " + decision.approved()));        }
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
                    .enable(new CheckpointFeature(new InMemoryCheckpointStore()))
                    .resumeValueConverter((parts, ctx) ->
                            jsonMapper.convertValue(((DataPart) parts.get(0)).data(), HotelApprovalResponse.class))
                    .build();

            AgentExecutor agentExecutor = new AgentExecutorAdapter(a2aAgent);
            return agentExecutor;
        }
    }
}
