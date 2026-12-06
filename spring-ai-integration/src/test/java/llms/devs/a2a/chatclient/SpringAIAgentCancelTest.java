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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
@Import({AgentCardConfig.class, AgentExecutorConfig.class})
public class SpringAIAgentCancelTest {

    @Value("${server.port}")
    private int port;

    @Test
    public void testCancelMidStream() throws Exception {
        AgentCard card = A2A.getAgentCard("http://localhost:" + port);

        // Tracks the server-assigned taskId from incoming events
        final CompletableFuture<String> taskIdFuture = new CompletableFuture<>();
        // Signals that at least one streaming chunk has been received
        final CountDownLatch firstChunkReceived = new CountDownLatch(1);
        // Resolves with the terminal TaskState observed on the SSE stream
        final CompletableFuture<TaskState> terminalStateFuture = new CompletableFuture<>();

        final AtomicInteger chunkCount = new AtomicInteger(0);
        final StringBuilder partialResponse = new StringBuilder();

        List<BiConsumer<ClientEvent, AgentCard>> consumers = new ArrayList<>();
        consumers.add((event, agentCard) -> {
            if (event instanceof TaskUpdateEvent tue) {
                Task task = tue.getTask();
                taskIdFuture.complete(task.id());

                if (tue.getUpdateEvent() instanceof TaskArtifactUpdateEvent update) {
                    String chunkText = extractTextFromParts(update.artifact().parts());
                    if (!chunkText.isEmpty()) {
                        int count = chunkCount.incrementAndGet();
                        partialResponse.append(chunkText);
                        System.out.print(chunkText);

                        // Signal the main test thread once streaming has actively started
                        if (count == 1) {
                            firstChunkReceived.countDown();
                        }
                    }
                }

                TaskState state = task.status().state();
                switch (state) {
                    case TaskState.TASK_STATE_SUBMITTED -> System.out.println("\nTask submitted: " + task.id());
                    case TaskState.TASK_STATE_WORKING -> { /* Actively streaming */ }
                    case TaskState.TASK_STATE_CANCELED -> {
                        System.out.println("\nTask canceled confirmed via SSE");
                        terminalStateFuture.complete(state);
                    }
                    case TaskState.TASK_STATE_COMPLETED -> {
                        System.out.println("\nTask completed unexpectedly before cancel");
                        terminalStateFuture.complete(state);
                    }
                    case TaskState.TASK_STATE_FAILED -> {
                        System.err.println("\nTask failed unexpectedly");
                        terminalStateFuture.complete(state);
                    }
                    default -> { }
                }
            }
        });

        Consumer<Throwable> streamingErrorHandler = (error) -> {
            System.err.println("Streaming error occurred: " + error.getMessage());
            terminalStateFuture.completeExceptionally(error);
        };

        try (Client client = Client.builder(card)
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .addConsumers(consumers)
                .streamingErrorHandler(streamingErrorHandler)
                .build()) {

            // 1. Request a long response so the LLM takes several seconds to generate
            client.sendMessage(A2A.toUserMessage(
                    "Write a detailed, 10-paragraph essay about the history of computing."
            ));

            // 2. Wait until the LLM has actually started streaming tokens
            String taskId = taskIdFuture.get(15, TimeUnit.SECONDS);
            boolean started = firstChunkReceived.await(30, TimeUnit.SECONDS);
            assertTrue(started, "Timed out waiting for the first streaming chunk from the LLM");

            // Give the stream a tiny window to emit a couple more chunks before canceling
            Thread.sleep(200);
            int chunksBeforeCancel = chunkCount.get();
            System.out.println("\n[Test] Sending cancelTask for taskId=" + taskId + " after " + chunksBeforeCancel + " chunks...");

            // 3. Cancel the task mid-stream
            //Task canceledTask = client.cancelTask(new CancelTaskParams(taskId));
            Task canceledTask = client.cancelTask(CancelTaskParams.builder().id(taskId).build());
            assertNotNull(canceledTask);
            assertEquals(TaskState.TASK_STATE_CANCELED, canceledTask.status().state());

            // 4. Verify the SSE stream terminates with TASK_STATE_CANCELED
            TaskState finalSseState = terminalStateFuture.get(15, TimeUnit.SECONDS);
            assertEquals(TaskState.TASK_STATE_CANCELED, finalSseState);

            // 5. Wait briefly to verify no additional LLM tokens leak through after cancellation
            Thread.sleep(500);
            int chunksAfterCancel = chunkCount.get();

            System.out.println("[Test] Chunks before cancel: " + chunksBeforeCancel + ", after cancel: " + chunksAfterCancel);
            System.out.println("[Test] Partial text received: " + partialResponse);

            assertFalse(partialResponse.isEmpty(), "Should have received partial output before cancellation");
            assertTrue(chunksAfterCancel - chunksBeforeCancel <= 2,
                    "Stream should stop emitting chunks promptly after source.close()");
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
