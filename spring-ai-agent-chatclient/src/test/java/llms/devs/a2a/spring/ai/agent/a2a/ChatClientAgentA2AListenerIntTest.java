package llms.devs.a2a.spring.ai.agent.a2a;

import io.spring.streamsource.Source;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.DataPart;
import org.a2aproject.sdk.spec.Part;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.RunEvent;
import org.springframework.ai.agent.a2a.client.A2AClientEvent;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.model.ModelEvent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Add a server-side AgentListener on ChatClientAgent to capture and assert the streamed
 * ModelFrameEvent (TextDelta / TextComplete) chunks
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class ChatClientAgentA2AListenerIntTest {

    @Value("${server.port}")
    private int port;

    @MockitoBean
    private ChatModel chatModel;

    @Autowired
    private ServerStreamRecorder streamRecorder;

    public record Itinerary(String destination, List<String> activities) {}

    public record ServerStreamRecorder(
            List<String> textDeltas,
            List<String> completedTexts
    ) {
        public ServerStreamRecorder() {
            this(new CopyOnWriteArrayList<>(), new CopyOnWriteArrayList<>());
        }

        public void clear() {
            this.textDeltas.clear();
            this.completedTexts.clear();
        }
    }

    @BeforeEach
    void setUpStreamingModel() {
        this.streamRecorder.clear();

        when(this.chatModel.getOptions()).thenReturn(ChatOptions.builder().build());

        Flux<ChatResponse> streamedChunks = Flux.just(
                chunk("{\"destination\":\"Incheon\","),
                chunk("\"activities\":[\"Day 1: Songdo Central Park\","),
                chunk("\"Day 2: Chinatown & Wolmido\"]}")
        );
        when(this.chatModel.stream(any(Prompt.class))).thenReturn(streamedChunks);
    }

    private static ChatResponse chunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    @Test
    public void testStreamingChatClientAgentOverA2A() throws Exception {
        A2ACardResolver resolver = A2ACardResolver.builder()
                .baseUrl("http://localhost:" + this.port)
                .httpClient(new JdkA2AHttpClient())
                .build();
        AgentCard card = resolver.getAgentCard();

        JsonMapper jsonMapper = new JsonMapper();

        Agent<String, Itinerary> remoteAgent = A2ARemoteAgent.builder(card)
                .inputType(String.class)
                .outputConverter(Itinerary.class, (artifacts, ctx) -> {
                    DataPart dataPart = (DataPart) artifacts.get(0).parts().get(0);
                    return jsonMapper.convertValue(dataPart.data(), Itinerary.class);
                })
                .build();

        Itinerary finalItinerary = null;

        try (AgentRun<Itinerary> run = remoteAgent.run("Plan a 2-day trip to Incheon")) {
            Source<AgentEvent> events = run.events();

            while (events.receiveNext()) {
                AgentEvent event = events.next();

                switch (event) {
                    case A2AClientEvent a2aEvent ->
                            System.out.println("[Client A2A Event] " + a2aEvent);

                    case RunEvent.RunCompletedEvent completed -> {
                        finalItinerary = (Itinerary) completed.result().output();
                        System.out.println("[Client Final Itinerary] " + finalItinerary);
                    }

                    default -> {}
                }
            }
        }

        // 1. Assert client received the final structured Itinerary over A2A
        assertNotNull(finalItinerary);
        assertEquals("Incheon", finalItinerary.destination());
        assertEquals(2, finalItinerary.activities().size());

        // 2. Assert server-side ChatClientAgent streamed TextDelta and TextComplete frames
        System.out.println("[Server TextDeltas] " + this.streamRecorder.textDeltas());
        System.out.println("[Server TextComplete] " + this.streamRecorder.completedTexts());

        assertThat(this.streamRecorder.textDeltas()).containsExactly(
                "{\"destination\":\"Incheon\",",
                "\"activities\":[\"Day 1: Songdo Central Park\",",
                "\"Day 2: Chinatown & Wolmido\"]}"
        );
        assertThat(this.streamRecorder.completedTexts()).containsExactly(
                "{\"destination\":\"Incheon\",\"activities\":[\"Day 1: Songdo Central Park\",\"Day 2: Chinatown & Wolmido\"]}"
        );
    }

    @TestConfiguration
    public static class ChatClientAgentExecutorConfig {

        @Bean
        public ServerStreamRecorder serverStreamRecorder() {
            return new ServerStreamRecorder();
        }

        @Bean
        public AgentExecutor agentExecutor(ChatModel chatModel, ServerStreamRecorder recorder) {
            ChatClient chatClient = ChatClient.builder(chatModel)
                    .defaultSystem("You are a travel planner. Return a structured itinerary for the requested trip.")
                    .build();

            // Register server-side AgentListener on ChatClientAgent to capture streamed frames
            Agent<String, Itinerary> chatClientAgent = ChatClientAgent.builder(chatClient)
                    .name("trip-planner")
                    .description("Plans structured travel itineraries.")
                    .outputType(Itinerary.class)
                    .listener(AgentListener.of(ModelEvent.ModelFrameEvent.class, frameEvent -> {
                        if (frameEvent.frame() instanceof ChatModelFrame.TextDelta delta) {
                            recorder.textDeltas().add(delta.text());
                        } else if (frameEvent.frame() instanceof ChatModelFrame.TextComplete complete) {
                            recorder.completedTexts().add(complete.text());
                        }
                    }))
                    .build();

            Agent<List<Part<?>>, List<Artifact>> a2aAgent = ConvertingAgent.builder(chatClientAgent)
                    .build();

            return new AgentExecutorAdapter(a2aAgent);
        }
    }
}
