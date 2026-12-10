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
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.serialization.SerializableStorage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class DomainObjectInterruptionResumptionIntTest {

    @Value("${server.port}")
    private int port;

    public record Trip(String destination, int days) {}
    public record Itinerary(String destination, List<String> activities) {}
    public record HotelApprovalRequest(String hotelName, int pricePerNight) {}
    public record HotelApprovalResponse(boolean approved, String comment) {}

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
        boolean interrupted = false;
        HotelApprovalRequest approvalRequest = null;

        // 1. Initial streaming run -> pauses when server throws InteractionRequiredException
        try (AgentRun<Itinerary> run = remoteAgent.run(new Trip("Paris", 3), runId)) {
            Source<AgentEvent> events = run.events();

            while (events.receiveNext()) {
                AgentEvent event = events.next();

                switch (event) {
                    case A2AClientEvent a2aEvent ->
                            System.out.println("[Initial A2A Event] " + a2aEvent);

                    // A2ANativeRemoteAgent emits the remote INPUT_REQUIRED message here
                    case ConversationEvent.MessageEvent messageEvent -> {
                        if (messageEvent.message() instanceof AssistantMessage assistantMessage
                                && assistantMessage.getText() != null) {
                            approvalRequest = jsonMapper.readValue(
                                    assistantMessage.getText(), HotelApprovalRequest.class);
                        }
                    }

                    case RunEvent.RunInterruptedEvent interruptedEvent -> {
                        interrupted = true;
                        System.out.println("Remote server paused for approval: " + approvalRequest);
                    }

                    case RunEvent.RunCompletedEvent completed ->
                            fail("Expected interruption before completion, but got: " + completed.result().output());

                    default -> System.out.println("Initial event: " + event);
                }
            }
        }

        assertTrue(interrupted, "Expected run to be interrupted for hotel approval");
        assertNotNull(approvalRequest, "Expected HotelApprovalRequest payload");
        assertEquals("Grand Hotel", approvalRequest.hotelName());

        // 2. Resume the interrupted run with a typed HotelApprovalResponse
        HotelApprovalResponse userDecision = new HotelApprovalResponse(true, "Looks great, book it!");
        Itinerary finalItinerary = null;

        try (AgentRun<Itinerary> resumedRun = remoteAgent.resumeRun(runId, userDecision)) {
            Source<AgentEvent> resumedEvents = resumedRun.events();

            while (resumedEvents.receiveNext()) {
                AgentEvent event = resumedEvents.next();

                switch (event) {
                    case A2AClientEvent a2aEvent ->
                            System.out.println("[Resumed A2A Event] " + a2aEvent);

                    case RunEvent.RunCompletedEvent completed -> {
                        finalItinerary = (Itinerary) completed.result().output();
                        System.out.println("Final Itinerary: " + finalItinerary);
                    }

                    case RunEvent.RunInterruptedEvent nextInterrupt ->
                            fail("Unexpected second interruption: " + nextInterrupt.payload());

                    default -> System.out.println("Resumed event: " + event);
                }
            }
        }

        assertNotNull(finalItinerary);
        assertEquals("Paris", finalItinerary.destination());
        assertTrue(finalItinerary.activities().stream().anyMatch(a -> a.contains("Grand Hotel")));
    }

    public static class HardcodedTripPlannerAgent extends AbstractAgent<Trip, Itinerary> {

        private static final SerializableStorage.Key<Trip> TRIP_STORAGE_KEY =
                SerializableStorage.Key.of("pendingTrip", new ParameterizedTypeReference<>() {});

        private final CheckpointStore checkpointStore;

        public HardcodedTripPlannerAgent(CheckpointStore checkpointStore) {
            super("trip-planner", "Returns a sample itinerary for a given trip.",
                    new ParameterizedTypeReference<>() {},
                    new ParameterizedTypeReference<>() {},
                    Map.of(),
                    ExecutionPipeline.builder().build());
            this.checkpointStore = checkpointStore;
        }

        @Override
        protected @NonNull Itinerary execute(@NonNull Trip trip, ExecutionContext context) {
            // 1. Store Trip in this subagent's SerializableStorage
            context.getStorage().set(TRIP_STORAGE_KEY, trip);

            // 2. Build a ResumeState matching the ConvertingAgent ("delegate") -> HardcodedTripPlannerAgent hierarchy
            ExecutionContext rootContext = context.getRoot();
            ResumeState leafState = ResumeState.forLeaf(
                    "approve-hotel",
                    context.getConversation().toSerializedForm(context.getJsonMapper()),
                    context.getStorage().toSerializedForm(),
                    context.getUsage(),
                    context.getJsonMapper().valueToTree(trip)
            );
            ResumeState rootState = ResumeState.forNonLeaf(
                    "delegate",
                    rootContext.getConversation().toSerializedForm(rootContext.getJsonMapper()),
                    rootContext.getStorage().toSerializedForm(),
                    leafState,
                    rootContext.getUsage(),
                    rootContext.getJsonMapper().nullNode()
            );

            // 3. Persist the snapshot so CheckpointFeature.onRunStart finds it on resume
            this.checkpointStore.save(context.getRunId(), rootState);

            throw new InteractionRequiredException(
                    new HotelApprovalRequest("Grand Hotel", 250),
                    context.getRunId(),
                    context.getPath()
            );
        }

        @Override
        protected @NonNull Itinerary resume(ExecutionContext context) {
            // 1. Restore the leaf ResumeState (automatically populates context.getStorage())
            context.restoreResumeState(ResumeState.class);

            // 2. Read Trip back from restored storage and consume the typed resume value
            Trip trip = context.getStorage().get(TRIP_STORAGE_KEY);
            HotelApprovalResponse decision = context.consumeResumeValue(new ParameterizedTypeReference<>() {});

            assertNotNull(trip, "Restored trip must not be null");
            assertNotNull(decision, "Resume value must not be null");

            return new Itinerary(
                    trip.destination(),
                    List.of(
                            "Day 1: Arrive in " + trip.destination(),
                            "Hotel Grand Hotel confirmed: " + decision.approved() + " (" + decision.comment() + ")"
                    )
            );
        }
    }

    @TestConfiguration
    public static class AgentExecutorConfig {
        @Bean
        public AgentExecutor agentExecutor() {
            CheckpointStore checkpointStore = new InMemoryCheckpointStore();
            Agent<Trip, Itinerary> plannerAgent = new HardcodedTripPlannerAgent(checkpointStore);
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
                    .resumeValueConverter((parts, ctx) ->
                            jsonMapper.convertValue(((DataPart) parts.get(0)).data(), HotelApprovalResponse.class))
                    .build();

            return new AgentExecutorAdapter(a2aAgent);
        }
    }
}
