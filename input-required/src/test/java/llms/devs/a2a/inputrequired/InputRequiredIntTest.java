package llms.devs.a2a.inputrequired;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.client.config.ClientConfig;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfig;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.*;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class InputRequiredIntTest {

    record PausedTask(String taskId, String contextId, String promptText) {}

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
        CompletableFuture<PausedTask> inputRequiredFuture = new CompletableFuture<>();
        CompletableFuture<String> completedFuture = new CompletableFuture<>();

        // 2. Register SSE event consumer
        BiConsumer<ClientEvent, AgentCard> sseConsumer = (event, agentCard) -> {
            if (event instanceof TaskUpdateEvent updateEvent) {
                var update = updateEvent.getUpdateEvent();

                if (update instanceof TaskStatusUpdateEvent statusEvent) {
                    TaskState state = statusEvent.status().state();
                    System.out.println("[SSE Status] State=" + state);

                    if (state == TaskState.TASK_STATE_INPUT_REQUIRED) {
                        String prompt = extractText(statusEvent.status().message());
                        inputRequiredFuture.complete(new PausedTask(
                                statusEvent.taskId(),
                                statusEvent.contextId(),
                                prompt
                        ));
                    } else if (state == TaskState.TASK_STATE_COMPLETED) {
                        completedFuture.complete("DONE");
                    }
                } else if (update instanceof TaskArtifactUpdateEvent artifactEvent) {
                    artifactEvent.artifact().parts().stream()
                            .filter(TextPart.class::isInstance)
                            .map(p -> ((TextPart) p).text())
                            .forEach(text -> System.out.println("[SSE Artifact] " + text));
                }
            }
        };

        // 3. Build SSE-capable Client
        ClientConfig config = new ClientConfig.Builder()
                .setStreaming(true)
                .setAcceptedOutputModes(List.of("text"))
                .build();

        Client client = Client.builder(card)
                .clientConfig(config)
                .addConsumers(List.of(sseConsumer))
                .streamingErrorHandler(Throwable::printStackTrace)
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfig())
                .build();

        // 4. Turn 1: Initiate task (opens SSE Stream #1)
        System.out.println(">>> Sending Turn 1: Hello World");
        client.sendMessage(A2A.toUserMessage("Hello World"));

        // Wait until SSE Stream #1 emits INPUT_REQUIRED and closes
        PausedTask paused = inputRequiredFuture.get(10, TimeUnit.SECONDS);
        System.out.println("Server asked: " + paused.promptText());

        // 5. Turn 2: Reply with the SAME taskId and contextId (opens SSE Stream #2)
        String replyText = "Alice";
        System.out.println(">>> Sending Turn 2: " + replyText + " (taskId=" + paused.taskId() + ")");
        Message followUpMessage = A2A.createUserTextMessage(
                replyText,
                paused.contextId(),
                paused.taskId()
        );
        client.sendMessage(followUpMessage);

        // Wait until SSE Stream #2 emits COMPLETED and closes
        completedFuture.get(10, TimeUnit.SECONDS);
        System.out.println("Workflow finished.");

        client.close();
    }

    private static String extractText(Message msg) {
        if (msg == null || msg.parts() == null) return "";
        return msg.parts().stream()
                .filter(TextPart.class::isInstance)
                .map(p -> ((TextPart) p).text())
                .findFirst()
                .orElse("");
    }
}
