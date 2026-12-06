package llms.devs.a2a.server;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.*;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class SendLongRunningTaskMessageIntTest {
    @Value("${server.port}")
    private int port;

    @Test
    public void testSendMessage() throws Exception {
        AgentCard card = A2A.getAgentCard("http://localhost:" + port);

        final CompletableFuture<String> messageResponse = new CompletableFuture<>();
        // 1. Use a StringBuilder to accumulate the full response text
        final StringBuilder fullResponse = new StringBuilder();

        List<BiConsumer<ClientEvent, AgentCard>> consumers = new ArrayList<>();
        consumers.add((event, agentCard) -> {
            if (event instanceof TaskUpdateEvent tue) {
                // 2. First, process and concatenate the artifact chunks from the current event.
                if (tue.getUpdateEvent() instanceof TaskArtifactUpdateEvent update) {
                    Artifact artifact = update.artifact();
                    String chunkText = extractTextFromParts(artifact.parts());
                    System.out.println(chunkText); // Real-time streaming output effect
                    fullResponse.append(chunkText);
                }

                // 3. Check the task status again; only terminate the Future when the task has either fully completed or failed.
                TaskState state = tue.getTask().status().state();
                switch (state) {
                    case TaskState.TASK_STATE_SUBMITTED -> System.out.println("\nTask created");
                    case TaskState.TASK_STATE_WORKING -> { /* Streaming output in progress */ }
                    case TaskState.TASK_STATE_COMPLETED -> {
                        System.out.println("\nTask finished");
                        messageResponse.complete(fullResponse.toString());
                    }
                    case TaskState.TASK_STATE_FAILED -> {
                        String errorMsg = "Task failed: " + tue.getTask().status().message();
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

            client.sendMessage(A2A.toUserMessage("Process this data"));

            String responseText = messageResponse.get();
            System.out.println("Final Response: " + responseText);
        }
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        public AgentExecutor agentExecutor() {
            return new AgentExecutor() {
                @Override
                public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
                    // 1. Initialize and begin operational state
                    if (context.getTask() == null) {
                        emitter.submit();
                    }
                    emitter.startWork();

                    // 2. Simulate streaming chunked output
                    List<String> chunks = List.of("The ", "sun ", "is ", "shining ", "in Paris!");
                    for (int i = 0; i < chunks.size(); i++) {
                        boolean isFirstChunk = (i == 0);
                        boolean isLastChunk = (i == chunks.size() - 1);

                        emitter.addArtifact(
                                List.of(new TextPart(chunks.get(i))),
                                "weather-stream-artifact",
                                "Weather Forecast",
                                null,
                                !isFirstChunk, // The first block must be false; subsequent blocks are true.
                                isLastChunk
                        );
                        try {
                            Thread.sleep(300);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new RuntimeException(e);
                        }
                    }

                    // 3. Mark the task as complete
                    emitter.complete();
                }

                @Override
                public void cancel(RequestContext context, AgentEmitter emitter) throws A2AError {
                    emitter.cancel();
                }
            };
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
