package llms.devs.a2a.chatclient;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.spec.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
@Import({AgentCardConfig.class, AgentExecutorConfig.class})
public class SpringAIAgentTest {
    @Value("${server.port}")
    private int port;

    @Test
    public void testSendMessage() throws Exception {
        AgentCard card = A2A.getAgentCard("http://localhost:" + port);

        final CompletableFuture<String> messageResponse = new CompletableFuture<>();
        final StringBuilder fullResponse = new StringBuilder();

        List<BiConsumer<ClientEvent, AgentCard>> consumers = new ArrayList<>();
        consumers.add((event, agentCard) -> {
            if (event instanceof TaskUpdateEvent tue) {
                if (tue.getUpdateEvent() instanceof TaskArtifactUpdateEvent update) {
                    Artifact artifact = update.artifact();
                    String chunkText = extractTextFromParts(artifact.parts());
                    System.out.print(chunkText);
                    fullResponse.append(chunkText);
                }

                TaskState state = tue.getTask().status().state();
                switch (state) {
                    case TaskState.TASK_STATE_SUBMITTED -> System.out.println("\nTask created");
                    case TaskState.TASK_STATE_WORKING -> { /* Streaming output in progress */ }
                    case TaskState.TASK_STATE_COMPLETED -> {
                        System.out.println("\nTask finished");
                        messageResponse.complete(fullResponse.toString());
                    }
                    case TaskState.TASK_STATE_FAILED -> {
                        Message statusMsg = tue.getTask().status().message();
                        String detail = (statusMsg != null) ? extractTextFromParts(statusMsg.parts()) : "Unknown error";
                        String errorMsg = "Task failed: " + detail;
                        System.err.println("\n" + errorMsg);
                        messageResponse.completeExceptionally(new RuntimeException(errorMsg));
                    }
                    default -> { }
                }
            }
        });

        Consumer<Throwable> streamingErrorHandler = (error) -> {
            System.err.println("Streaming error occurred: " + error.getMessage());
            error.printStackTrace();
            messageResponse.completeExceptionally(error);
        };

        try (Client client = Client.builder(card)
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .addConsumers(consumers)
                .streamingErrorHandler(streamingErrorHandler)
                .build()) {

            client.sendMessage(A2A.toUserMessage("How do I create a REST controller in Spring boot 4?"));

            // Timeout safeguard prevents indefinite hanging if the stream fails silently
            String responseText;
            try {
                responseText = messageResponse.get(60, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                throw new AssertionError("Timed out waiting for A2A task completion after 60s. Partial output: " + fullResponse, e);
            }

            System.out.println("Final Response: " + responseText);
            assertNotNull(responseText);
            assertFalse(responseText.isBlank(), "Expected non-empty response from LLM");
        }
    }

    private static String extractTextFromParts(List<Part<?>> parts) {
        if (parts == null) return "";
        StringBuilder textBuilder = new StringBuilder();
        for (Part<?> part : parts) {
            if (part instanceof TextPart textPart) {
                textBuilder.append(textPart.text());
            }
        }
        return textBuilder.toString();
    }
}
