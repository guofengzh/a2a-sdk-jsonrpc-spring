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
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;
import org.springframework.ai.agent.conversation.ConversationEvent;
import org.springframework.ai.agent.serialization.SerializableStorage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 *  Support multi-turn interruptions
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class MultiturnInterruptionsIntTest {

    @Value("${server.port}")
    private int port;

    public record Trip(String destination, int days) {}
    public record Itinerary(String destination, List<String> activities) {}

    // For first approval request & response
    public record HotelApprovalRequest(String hotelName, int pricePerNight) {}
    public record HotelApprovalResponse(boolean approved, String comment) {}

    // For second approval request & response
    public record FlightApprovalRequest(String airline, int price) {}
    public record FlightApprovalResponse(boolean confirmed, String seatPreference) {}

    @Test
    public void testInterruptionAndResumption() throws Exception {
        A2ACardResolver resolver = A2ACardResolver.builder()
                .baseUrl("http://localhost:" + port)
                .httpClient(new JdkA2AHttpClient())
                .build();
        AgentCard card = resolver.getAgentCard();

        JsonMapper jsonMapper = new JsonMapper();

        Agent<Trip, Itinerary> remoteAgent = A2ARemoteAgent.builder(card)
                .inputType(Trip.class)
                .outputConverter(Itinerary.class, (artifacts, ctx) ->
                        jsonMapper.convertValue(((DataPart) artifacts.get(0).parts().get(0)).data(), Itinerary.class))
                .enable(new CheckpointFeature(new InMemoryCheckpointStore()))
                .build();

        // Must pass explicit runId to run(...) so resumeRun(runId, ...) can look up the checkpoint
        RunIdentification runId = RunIdentification.random();
        Object pendingRequest = null;

       // Turn 1: Start run
        try (AgentRun<Itinerary> run = remoteAgent.run(new Trip("Paris", 3), runId)) {
            pendingRequest = drainUntilPauseOrComplete(run, jsonMapper);
        }
        assertInstanceOf(HotelApprovalRequest.class, pendingRequest);

        // Turn 2: Resume with HotelApprovalResponse -> pauses again with FlightApprovalRequest
        try (AgentRun<Itinerary> secondRun = remoteAgent.resumeRun(runId, new HotelApprovalResponse(true, "Book hotel"))) {
            pendingRequest = drainUntilPauseOrComplete(secondRun, jsonMapper);
        }
        assertInstanceOf(FlightApprovalRequest.class, pendingRequest);

        // Turn 3: Resume with FlightApprovalResponse -> completes with final Itinerary
        Itinerary finalItinerary = null;
        try (AgentRun<Itinerary> thirdRun = remoteAgent.resumeRun(runId, new FlightApprovalResponse(true, "Window"))) {
            Source<AgentEvent> events = thirdRun.events();
            while (events.receiveNext()) {
                if (events.next() instanceof RunEvent.RunCompletedEvent completed) {
                    finalItinerary = (Itinerary) completed.result().output();
                }
            }
        }
        assertNotNull(finalItinerary);
    }

    private static Object drainUntilPauseOrComplete(AgentRun<Itinerary> run, JsonMapper jsonMapper) throws Exception {
        Source<AgentEvent> events = run.events();
        Object requestPayload = null;
        while (events.receiveNext()) {
            AgentEvent event = events.next();
            if (event instanceof ConversationEvent.MessageEvent msgEvent
                    && msgEvent.message() instanceof AssistantMessage assistantMsg
                    && assistantMsg.getText() != null) {
                String json = assistantMsg.getText();
                requestPayload = json.contains("hotelName")
                        ? jsonMapper.readValue(json, HotelApprovalRequest.class)
                        : jsonMapper.readValue(json, FlightApprovalRequest.class);
            } else if (event instanceof RunEvent.RunInterruptedEvent) {
                return requestPayload;
            }
        }
        return null;
    }

    public static class HardcodedTripPlannerAgent extends AbstractAgent<Trip, Itinerary> {

        private static final SerializableStorage.Key<Trip> TRIP_KEY =
                SerializableStorage.Key.of("pendingTrip", new ParameterizedTypeReference<>() {});
        private static final SerializableStorage.Key<String> STEP_KEY =
                SerializableStorage.Key.of("approvalStep", new ParameterizedTypeReference<>() {});
        private static final SerializableStorage.Key<HotelApprovalResponse> HOTEL_DECISION_KEY =
                SerializableStorage.Key.of("hotelDecision", new ParameterizedTypeReference<>() {});

        public HardcodedTripPlannerAgent() {
            super("trip-planner", "Plans a trip with multi-turn hotel and flight approvals.",
                    new ParameterizedTypeReference<>() {},
                    new ParameterizedTypeReference<>() {},
                    Map.of(),
                    ExecutionPipeline.builder().build());
        }

        @Override
        protected @NonNull Itinerary execute(@NonNull Trip trip, ExecutionContext context) {
            // Turn 1: Save trip and step, then pause for hotel approval
            context.getStorage().set(TRIP_KEY, trip);
            context.getStorage().set(STEP_KEY, "AWAITING_HOTEL");

            throw new InteractionRequiredException(
                    new HotelApprovalRequest("Grand Hotel", 250),
                    context.getRunId(),
                    context.getPath()
            );
        }

        @Override
        protected @NonNull Itinerary resume(ExecutionContext context) {
            // Restores the latest snapshot saved by InteractionCheckpointFeature
            context.restoreResumeState(ResumeState.class);

            String step = context.getStorage().get(STEP_KEY);
            Trip trip = context.getStorage().get(TRIP_KEY);

            if ("AWAITING_HOTEL".equals(step)) {
                HotelApprovalResponse hotelDecision = context.consumeResumeValue(new ParameterizedTypeReference<>() {});

                // Save Turn 1 decision & advance step before throwing Turn 2 interruption
                context.getStorage().set(HOTEL_DECISION_KEY, hotelDecision);
                context.getStorage().set(STEP_KEY, "AWAITING_FLIGHT");

                // InteractionCheckpointFeature catches this 2nd exception and updates the snapshot!
                throw new InteractionRequiredException(
                        new FlightApprovalRequest("Korean Air", 600),
                        context.getRunId(),
                        context.getPath()
                );
            }

            if ("AWAITING_FLIGHT".equals(step)) {
                HotelApprovalResponse hotelDecision = context.getStorage().get(HOTEL_DECISION_KEY);
                FlightApprovalResponse flightDecision = context.consumeResumeValue(new ParameterizedTypeReference<>() {});

                return new Itinerary(
                        trip.destination(),
                        List.of(
                                "Day 1: Arrive in " + trip.destination() + " via Korean Air (" + flightDecision.seatPreference() + ")",
                                "Hotel Grand Hotel confirmed: " + hotelDecision.approved() + " (" + hotelDecision.comment() + ")",
                                "Flight confirmed: " + flightDecision.confirmed()
                        )
                );
            }

            throw new IllegalStateException("Unexpected resume step: " + step);
        }
    }

    @TestConfiguration
    public static class AgentExecutorConfig {
        @Bean
        public AgentExecutor agentExecutor() {
            CheckpointStore checkpointStore = new InMemoryCheckpointStore();
            Agent<Trip, Itinerary> plannerAgent = new HardcodedTripPlannerAgent();
            JsonMapper jsonMapper = new JsonMapper();

            Agent<List<Part<?>>, List<Artifact>> a2aAgent = ConvertingAgent.builder(plannerAgent)
                    .inputConverter((parts, context) -> {
                        Part<?> first = parts.get(0);
                        if (first instanceof TextPart textPart) {
                            return new Trip(textPart.text(), 3);
                        }
                        if (first instanceof DataPart dataPart) {
                            return jsonMapper.convertValue(dataPart.data(), Trip.class);
                        }
                        throw new IllegalArgumentException("Unsupported part: " + first.getClass().getSimpleName());
                    })
                    .enable(new CheckpointFeature(checkpointStore))
                    .enable(new InteractionCheckpointFeature(checkpointStore))
                    .resumeValueConverter((parts, ctx) -> {
                        // Because ConvertingAgent's resumeValueConverter receives List<Part<?>> for every resume turn
                        // without knowing the target Java class upfront, inspect the JSON map keys inside DataPart#data()
                        // to deserialize into the right record:
                        DataPart dataPart = (DataPart) parts.get(0);
                        if (dataPart.data() instanceof Map<?, ?> map && map.containsKey("seatPreference")) {
                            return jsonMapper.convertValue(dataPart.data(), FlightApprovalResponse.class);
                        }
                        return jsonMapper.convertValue(dataPart.data(), HotelApprovalResponse.class);
                    })
                    .build();

            return new AgentExecutorAdapter(a2aAgent);
        }
    }
}
