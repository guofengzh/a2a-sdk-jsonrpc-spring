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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class ChatClientAgentA2AIntTest {

    @Value("${server.port}")
    private int port;

    @MockitoBean
    private ChatModel chatModel;

    public record Itinerary(String destination, List<String> activities) {}

    @BeforeEach
    void setUpStreamingModel() {
        // 1. Stub getOptions() so DefaultChatClientUtils.toChatClientRequest() can call .mutate()
        when(this.chatModel.getOptions()).thenReturn(ChatOptions.builder().build());

        // 2. Stub stream(Prompt) with simulated JSON chunks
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

        // 1. Client sends String prompt -> receives structured Itinerary
        Agent<String, Itinerary> remoteAgent = A2ARemoteAgent.builder(card)
                .inputType(String.class)
                .outputConverter(Itinerary.class, (artifacts, ctx) -> {
                    DataPart dataPart = (DataPart) artifacts.get(0).parts().get(0);
                    return jsonMapper.convertValue(dataPart.data(), Itinerary.class);
                })
                .build();

        Itinerary finalItinerary = null;

        // 2. .run(...) enables A2A streaming -> triggers ChatClientAgent streaming on the server
        try (AgentRun<Itinerary> run = remoteAgent.run("Plan a 2-day trip to Incheon")) {
            Source<AgentEvent> events = run.events();

            while (events.receiveNext()) {
                AgentEvent event = events.next();

                switch (event) {
                    case A2AClientEvent a2aEvent ->
                            System.out.println("[A2A Event] " + a2aEvent);

                    case ModelEvent.ModelFrameEvent frameEvent -> {
                        if (frameEvent.frame() instanceof ChatModelFrame.TextDelta delta) {
                            System.out.print(delta.text());
                        }
                    }

                    case RunEvent.RunCompletedEvent completed -> {
                        finalItinerary = (Itinerary) completed.result().output();
                        System.out.println("\n[Final Itinerary] " + finalItinerary);
                    }

                    default -> System.out.println("[Lifecycle Event] " + event);
                }
            }
        }

        assertNotNull(finalItinerary);
        assertEquals("Incheon", finalItinerary.destination());
        assertEquals(2, finalItinerary.activities().size());
    }

    @TestConfiguration
    public static class ChatClientAgentExecutorConfig {

        @Bean
        public AgentExecutor agentExecutor(ChatModel chatModel) {
            // 1. System instructions are configured on ChatClient via .defaultSystem(...)
            ChatClient chatClient = ChatClient.builder(chatModel)
                    .defaultSystem("You are a travel planner. Return a structured itinerary for the requested trip.")
                    .build();

            // 2. ChatClientAgent takes String input by default and converts output to Itinerary
            Agent<String, Itinerary> chatClientAgent = ChatClientAgent.builder(chatClient)
                    .name("trip-planner")
                    .description("Plans structured travel itineraries.")
                    .outputType(Itinerary.class)
                    .build();

            // 3. ConvertingAgent maps TextPart -> String and Itinerary -> Artifact(DataPart) automatically
            Agent<List<Part<?>>, List<Artifact>> a2aAgent = ConvertingAgent.builder(chatClientAgent)
                    .build();

            return new AgentExecutorAdapter(a2aAgent);
        }
    }
}
