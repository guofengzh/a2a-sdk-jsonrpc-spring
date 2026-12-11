package llms.devs.a2a.spring.ai.agent.a2a;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.spring.streamsource.Source;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.*;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.*;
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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * add a polymorphic @JsonTypeInfo sealed interface for approval requests/responses
 * so Jackson deserializes multi-turn payloads automatically without checking JSON keys
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class MultiturnInterruptionsWithJsonTypeIntTest {

    @Value("${server.port}")
    private int port;

    public record Trip(String destination, int days) {}
    public record Itinerary(String destination, List<String> activities) {}

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = HotelApprovalRequest.class, name = "hotel_request"),
            @JsonSubTypes.Type(value = FlightApprovalRequest.class, name = "flight_request")
    })
    public sealed interface ApprovalRequest permits HotelApprovalRequest, FlightApprovalRequest {}

    public record HotelApprovalRequest(String hotelName, int pricePerNight) implements ApprovalRequest {}
    public record FlightApprovalRequest(String airline, int price) implements ApprovalRequest {}

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = HotelApprovalResponse.class, name = "hotel_response"),
            @JsonSubTypes.Type(value = FlightApprovalResponse.class, name = "flight_response")
    })
    public sealed interface ApprovalResponse permits HotelApprovalResponse, FlightApprovalResponse {}

    public record HotelApprovalResponse(boolean approved, String comment) implements ApprovalResponse {}
    public record FlightApprovalResponse(boolean confirmed, String seatPreference) implements ApprovalResponse {}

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

    private static ApprovalRequest drainUntilPauseOrComplete(AgentRun<Itinerary> run, JsonMapper jsonMapper)
            throws Exception {
        Source<AgentEvent> events = run.events();
        ApprovalRequest requestPayload = null;
        while (events.receiveNext()) {
            AgentEvent event = events.next();
            if (event instanceof ConversationEvent.MessageEvent msgEvent
                    && msgEvent.message() instanceof AssistantMessage assistantMsg
                    && assistantMsg.getText() != null) {
                requestPayload = jsonMapper.readValue(assistantMsg.getText(), ApprovalRequest.class);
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
            context.restoreResumeState(ResumeState.class);

            Trip trip = context.getStorage().get(TRIP_KEY);
            ApprovalResponse response = context.consumeResumeValue(new ParameterizedTypeReference<>() {});

            return switch (response) {
                case HotelApprovalResponse hotelDecision -> {
                    context.getStorage().set(HOTEL_DECISION_KEY, hotelDecision);
                    throw new InteractionRequiredException(
                            new FlightApprovalRequest("Korean Air", 600),
                            context.getRunId(),
                            context.getPath()
                    );
                }
                case FlightApprovalResponse flightDecision -> {
                    HotelApprovalResponse hotelDecision = context.getStorage().get(HOTEL_DECISION_KEY);
                    yield new Itinerary(
                            trip.destination(),
                            List.of(
                                    "Day 1: Arrive in " + trip.destination() + " via Korean Air ("
                                            + flightDecision.seatPreference() + ")",
                                    "Hotel Grand Hotel confirmed: " + hotelDecision.approved()
                                            + " (" + hotelDecision.comment() + ")",
                                    "Flight confirmed: " + flightDecision.confirmed()
                            )
                    );
                }
                case null -> throw new IllegalStateException("Expected non-null ApprovalResponse");
            };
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
                        DataPart dataPart = (DataPart) parts.get(0);
                        return jsonMapper.convertValue(dataPart.data(), ApprovalResponse.class);
                    })
                    .build();

            return new AgentExecutorAdapter(a2aAgent);
        }
    }
}
