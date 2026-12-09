package llms.devs.a2a.server;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.TextPart;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class SendImmediateResponseMessageIntTest {
    @Value("${server.port}")
    private int port;

    @Test
    public void testSendMessage() throws Exception {

        final CompletableFuture<String> messageResponse = new CompletableFuture<>();

        A2ACardResolver resolver = A2ACardResolver.builder()
                .baseUrl("http://localhost:" + port)
                .httpClient(new JdkA2AHttpClient())
                .build();
        AgentCard card = resolver.getAgentCard();

        try (Client client = Client.builder(card)
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .addConsumer((event, agentCard) -> {
                    if (event instanceof MessageEvent me) {
                        messageResponse.complete("" + me.getMessage().parts());
                    }
                })
                .streamingErrorHandler((error) -> {
                    System.err.println("Streaming error occurred: " + error.getMessage());
                    error.printStackTrace();
                    messageResponse.completeExceptionally(error);
                })
                .build()) {

            // Send messages - client automatically closed when done
            client.sendMessage(A2A.toUserMessage("Tell me a joke"));

            String responseText = messageResponse.get();
            System.out.println("Response: " + responseText);
        }
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        public AgentExecutor agentExecutor() {
            return new AgentExecutor() {
                @Override
                public void execute(@NonNull RequestContext context, @NonNull AgentEmitter emitter) throws A2AError {
                    String userMessage = extractTextFromParts(context.getMessage().parts());
                    emitter.sendMessage("Hello, " + userMessage);
                }

                @Override
                public void cancel(@NonNull RequestContext context, @NonNull AgentEmitter emitter) throws A2AError {
                    emitter.cancel();
                }
            };
        }
    }

    private static String extractTextFromParts(List<Part<?>> parts) {
        StringBuilder textBuilder = new StringBuilder();
        for (Part<?> part : parts) {
            if (part instanceof TextPart textPart) {
                textBuilder.append(textPart.text());
            }
        }
        return textBuilder.toString();
    }
}
