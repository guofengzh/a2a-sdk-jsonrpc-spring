package llms.devs.a2a.chatclient;

import io.spring.streamsource.Source;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.TextPart;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Flow;

@TestConfiguration
public class SpringAIAgentConfig {

    // Track active Sources so cancel() can close them directly
    private final Map<String, Source<String>> activeSources = new ConcurrentHashMap<>();

    @Bean
    public AgentExecutor agentExecutor(ChatClient.Builder chatClientBuilder) {
        ChatClient chatClient = chatClientBuilder.build();

        return new AgentExecutor() {
            @Override
            public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
                if (context.getTask() == null) {
                    emitter.submit();
                }
                emitter.startWork();

                String taskId = context.getTaskId();
                String userPrompt = extractTextFromParts(context.getMessage().parts());
                String artifactId = "ai-response-" + UUID.randomUUID();

                // 1. Obtain Reactor Flux and bridge it to a JDK Flow.Publisher
                Flux<String> contentFlux = chatClient.prompt()
                        .user(userPrompt)
                        .stream()
                        .content()
                        .filter(chunk -> chunk != null && !chunk.isEmpty());

                Flow.Publisher<String> flowPublisher =
                        org.reactivestreams.FlowAdapters.toFlowPublisher(contentFlux);

                // 2. Wrap the Flow.Publisher as an imperative stream-source Source<String>
                boolean isFirstChunk = true;
                try (Source<String> source = io.spring.streamsource.flow.FlowSourceAdapter.toSource(flowPublisher)) {
                    activeSources.put(taskId, source);

                    // 3. Simple blocking loop: blocks on receiveNext() until a chunk arrives or stream ends
                    while (source.receiveNext()) {
                        String chunk = source.next();
                        emitter.addArtifact(
                                List.of(new TextPart(chunk)),
                                artifactId,
                                "AI Response",
                                null,
                                !isFirstChunk, // false on first chunk, true thereafter
                                false
                        );
                        isFirstChunk = false;
                    }

                    // 4. Close out the artifact once the stream finishes normally
                    if (!isFirstChunk) {
                        emitter.addArtifact(
                                List.of(new TextPart("")),
                                artifactId,
                                "AI Response",
                                null,
                                true,
                                true
                        );
                    }
                    emitter.complete();

                } catch (Exception e) {
                    // If cancel() closed the source, avoid overwriting CANCELED with FAILED
                    if (!activeSources.containsKey(taskId)) {
                        return;
                    }
                    Message errorMessage = Message.builder()
                            .role(Message.Role.ROLE_AGENT)
                            .parts(List.of(new TextPart("LLM generation error: " + e.getMessage())))
                            .build();
                    emitter.fail(errorMessage);
                } finally {
                    activeSources.remove(taskId);
                }
            }

            @Override
            public void cancel(RequestContext context, AgentEmitter emitter) throws A2AError {
                String taskId = context.getTaskId();
                if (taskId != null) {
                    // Removing before closing signals to execute() that this was an intentional cancel
                    Source<String> source = activeSources.remove(taskId);
                    if (source != null) {
                        try {
                            source.close(); // Cancels upstream Flow.Subscription and unblocks receiveNext()
                        } catch (Exception ignored) {
                        }
                    }
                }
                emitter.cancel();
            }
        };
    }

    private static String extractTextFromParts(List<org.a2aproject.sdk.spec.Part<?>> parts) {
        if (parts == null) return "";
        StringBuilder sb = new StringBuilder();
        for (var part : parts) {
            if (part instanceof TextPart tp) {
                sb.append(tp.text());
            }
        }
        return sb.toString();
    }
}
