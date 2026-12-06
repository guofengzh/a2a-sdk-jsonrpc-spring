package llms.devs.a2a.chatclient;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.TextPart;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Key Design Details
 *
 * 1. Why use `CountDownLatch` instead of `Flux.toIterable()`?
 * While `toIterable()` can convert a reactive stream into a blocking iterable, it does not expose a
 * `Disposable` handle. By using `subscribe()` in conjunction with `CountDownLatch` and `ConcurrentHashMap`,
 * we can immediately invoke `subscription.dispose()` when a user clicks "Stop Generation" (triggering an
 * A2A "cancel" request). This terminates the connection to models like OpenAI, DeepSeek, or Ollama,
 * preventing the unnecessary consumption of tokens in the background.
 * 2. Why filter out empty strings (`.filter(...)`)?
 * Some large language models (such as those using OpenAI-compatible APIs) may return a first chunk containing
 * only `role: "assistant"` with an empty `content` field (`""`). Filtering out these empty strings ensures that
 * the `isFirstChunk` state accurately corresponds to the arrival of the first set of actual, valid content.
 * 3. Handling the final chunk (`lastChunk = true`):
 * Sending a `TextPart("")` with `append = true` and `lastChunk = true` within the `onComplete` callback ensures
 * that the text content reconstructed by the client remains unaffected, while strictly adhering to the A2A protocol
 * specifications regarding the lifecycle of an "Artifact."
 */
@TestConfiguration
public class SpringAIAgentConfig {

    // Store the active stream subscription to enable the interruption of large model generation
    // when the client explicitly calls `cancel()`.
    private final Map<String, Disposable> activeStreams = new ConcurrentHashMap<>();

    @Bean
    public AgentExecutor agentExecutor(ChatClient.Builder chatClientBuilder) {
        ChatClient chatClient = chatClientBuilder.build();

        return new AgentExecutor() {
            /**
             * Thread synchronization:
             * `ChatClient.prompt(...).stream().content()` returns a reactive stream—specifically a
             * `Flux<String>`—whereas the `AgentExecutor.execute()` method in the A2A Java SDK operates
             * on a synchronous, blocking thread model (meaning the framework might consider the execution
             * complete or release context resources as soon as the `execute()` method returns). We Use a
             * blocking subscription (such as `CountDownLatch`) to keep the `execute` method active, while
             * ensuring that the streaming generation from the large language model can be immediately
             * interrupted when `cancel()` is triggered (thereby saving on token consumption).
             */
            @Override
            public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
                // 1. Initialize task status
                if (context.getTask() == null) {
                    emitter.submit();
                }
                emitter.startWork();

                String taskId = context.getTask().id();
                String userPrompt = extractTextFromParts(context.getMessage().parts());
                String artifactId = "ai-response-" + UUID.randomUUID();

                // Status tracking variables
                AtomicBoolean isFirstChunk = new AtomicBoolean(true);
                CountDownLatch completionLatch = new CountDownLatch(1);
                AtomicReference<Throwable> streamError = new AtomicReference<>();

                // 2. Call Spring AI 2.1.0 ChatClient to get streaming output
                Flux<String> contentFlux = chatClient.prompt()
                        .user(userPrompt)
                        .stream()
                        .content();

                // 3. Subscribe to a stream and bridge it to an AgentEmitter
                Disposable subscription = contentFlux
                        // Filter out empty strings that might be emitted at the beginning or end of the stream
                        .filter(chunk -> chunk != null && !chunk.isEmpty())
                        .subscribe(
                                chunk -> {
                                    // First block append=false (create), subsequent blocks append=true (append).）
                                    boolean first = isFirstChunk.getAndSet(false);
                                    emitter.addArtifact(
                                            List.of(new TextPart(chunk)),
                                            artifactId,
                                            "AI Response",
                                            null,
                                            !first,
                                            false // Do not mark `lastChunk` during the streaming process for the time being.
                                    );
                                },
                                error -> {
                                    streamError.set(error);
                                    completionLatch.countDown();
                                },
                                () -> {
                                    // 4. Normal stream termination: If any content has been output, close the Artifact
                                    // by sending an empty-text chunk with `lastChunk=true`.
                                    if (!isFirstChunk.get()) {
                                        emitter.addArtifact(
                                                List.of(new TextPart("")),
                                                artifactId,
                                                "AI Response",
                                                null,
                                                true,
                                                true // Explicitly inform the client that the Artifact has been fully transmitted
                                        );
                                    }
                                    completionLatch.countDown();
                                }
                        );

                // Register a subscription handle to support cancellation
                activeStreams.put(taskId, subscription);

                try {
                    // 5. Blocks the current execution thread until the large model's streaming output is complete,
                    // encounters an error, or is cancelled.
                    completionLatch.await();

                    if (streamError.get() != null) {
                        //emitter.fail(A2A.toAgentMessage("LLM generation error: " + streamError.get().getMessage()));
                        Message errorMessage = Message.builder()
                                .role(Message.Role.ROLE_AGENT)
                                .parts(List.of(new TextPart("LLM generation error: " + streamError.get().getMessage())))
                                .build();
                        emitter.fail(errorMessage);
                    } else if (!subscription.isDisposed()) {
                        emitter.complete();
                    }
                } catch (InterruptedException e) {
                    subscription.dispose();
                    Thread.currentThread().interrupt();
                    emitter.cancel();
                } finally {
                    activeStreams.remove(taskId);
                }
            }

            @Override
            public void cancel(RequestContext context, AgentEmitter emitter) throws A2AError {
                if (context.getTask() != null) {
                    String taskId = context.getTask().id();
                    Disposable subscription = activeStreams.remove(taskId);
                    if (subscription != null && !subscription.isDisposed()) {
                        // Immediately terminate the underlying HTTP connection to stop the large model
                        // from continuing its inference and incurring further charges.
                        subscription.dispose();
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
