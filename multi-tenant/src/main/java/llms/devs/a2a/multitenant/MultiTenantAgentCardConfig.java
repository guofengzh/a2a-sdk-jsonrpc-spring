package llms.devs.a2a.multitenant;

import io.spring.streamsource.Source;
import io.spring.streamsource.flow.FlowSourceAdapter;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.*;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.FlowAdapters;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Flow;

/**
 * This configuration registers multiple tenants (e.g., "default", "coding-agent", "travel-agent"),
 * each with its own system prompt, public AgentCard, and optional extended AgentCard.
 */
@Configuration
public class MultiTenantAgentCardConfig {

    @Value("${server.port:8080}")
    private int port;

    /**
     * Encapsulates a single tenant's system prompt and its public/extended AgentCards.
     */
    public record TenantAgentDefinition(
            String tenantId,
            String systemPrompt,
            AgentCard publicCard,
            @Nullable AgentCard extendedCard
    ) {}

    /**
     * Central registry mapping tenantId -> TenantAgentDefinition.
     */
    @Bean
    public Map<String, TenantAgentDefinition> tenantAgentRegistry() {
        String baseUrl = "http://localhost:" + port;

        // Tenant 1: Default General Assistant
        TenantAgentDefinition defaultAgent = new TenantAgentDefinition(
                "default",
                "You are a helpful, concise general-purpose AI assistant.",
                buildCard(
                        "General Assistant",
                        "default",
                        "Handles general Q&A and everyday tasks.",
                        baseUrl,
                        false,
                        List.of(buildSkill("general_chat", "General Chat", "General Q&A", List.of("chat", "general")))
                ),
                null
        );

        // Tenant 2: Coding Specialist
        TenantAgentDefinition codingAgent = new TenantAgentDefinition(
                "coding-agent",
                "You are a senior Java and Spring Boot architect. Provide clean, production-grade code with brief explanations.",
                buildCard(
                        "Java & Spring Architect",
                        "coding-agent",
                        "Specializes in Java 21+, Spring Boot, and A2A SDK development.",
                        baseUrl,
                        true,
                        List.of(buildSkill("code_generation", "Code Generation", "Writes Java and Spring code", List.of("java", "spring", "coding")))
                ),
                buildCard(
                        "Java & Spring Architect (Extended)",
                        "coding-agent",
                        "Full access including security auditing and architecture reviews.",
                        baseUrl,
                        true,
                        List.of(
                                buildSkill("code_generation", "Code Generation", "Writes Java and Spring code", List.of("java", "spring", "coding")),
                                buildSkill("security_audit", "Security Audit", "Performs deep vulnerability analysis", List.of("security", "audit"))
                        )
                )
        );

        // Tenant 3: Travel & Concierge Specialist
        TenantAgentDefinition travelAgent = new TenantAgentDefinition(
                "travel-agent",
                "You are an expert travel planner. Give practical itineraries, local transit tips, and dining recommendations.",
                buildCard(
                        "Travel Concierge",
                        "travel-agent",
                        "Plans personalized itineraries and local travel advice.",
                        baseUrl,
                        false,
                        List.of(buildSkill("trip_planning", "Trip Planning", "Creates custom travel itineraries", List.of("travel", "itinerary")))
                ),
                null
        );

        return Map.of(
                defaultAgent.tenantId(), defaultAgent,
                codingAgent.tenantId(), codingAgent,
                travelAgent.tenantId(), travelAgent
        );
    }

    /**
     * Routes execution by context.getTenant() and applies the tenant's dedicated system prompt.
     */
    @Bean
    public AgentExecutor agentExecutor(
            ChatClient.Builder chatClientBuilder,
            Map<String, TenantAgentDefinition> registry
    ) {
        ChatClient chatClient = chatClientBuilder.build();
        Map<String, Source<String>> activeSources = new ConcurrentHashMap<>();
        TenantAgentDefinition fallback = registry.get("default");

        return new AgentExecutor() {
            @Override
            public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
                if (context.getTask() == null) {
                    emitter.submit();
                }
                emitter.startWork();

                // 1. Resolve the tenant's system prompt from RequestContext
                //    (Note: Make sure your HTTP controller / DefaultCallContextFactory passes the JSON-RPC tenant
                //    field through so context.getTenant() is populated during sendMessage requests.)
                String tenant = context.getTenant();
                String key = (tenant == null || tenant.isBlank()) ? "default" : tenant;
                TenantAgentDefinition agentDef = registry.getOrDefault(key, fallback);

                String taskId = context.getTaskId();
                String userPrompt = extractTextFromParts(context.getMessage().parts());
                String artifactId = "ai-response-" + UUID.randomUUID();

                // 2. Apply the tenant-specific system prompt to Spring AI ChatClient
                Flux<String> contentFlux = chatClient.prompt()
                        .system(agentDef.systemPrompt())
                        .user(userPrompt)
                        .stream()
                        .content()
                        .filter(chunk -> chunk != null && !chunk.isEmpty());

                Flow.Publisher<String> flowPublisher = FlowAdapters.toFlowPublisher(contentFlux);

                boolean isFirstChunk = true;
                try (Source<String> source = FlowSourceAdapter.toSource(flowPublisher)) {
                    activeSources.put(taskId, source);

                    while (source.receiveNext()) {
                        String chunk = source.next();
                        emitter.addArtifact(
                                List.of(new TextPart(chunk)),
                                artifactId,
                                agentDef.publicCard().name() + " Response",
                                null,
                                !isFirstChunk,
                                false
                        );
                        isFirstChunk = false;
                    }

                    if (!isFirstChunk) {
                        emitter.addArtifact(
                                List.of(new TextPart("")),
                                artifactId,
                                agentDef.publicCard().name() + " Response",
                                null,
                                true,
                                true
                        );
                    }
                    emitter.complete();

                } catch (Exception e) {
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
                    Source<String> source = activeSources.remove(taskId);
                    if (source != null) {
                        try {
                            source.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
                emitter.cancel();
            }
        };
    }

    private static AgentCard buildCard(
            String name,
            String tenantId,
            String description,
            String url,
            boolean hasExtendedCard,
            List<AgentSkill> skills
    ) {
        String tenantUrl = "default".equals(tenantId) ? url : url + "/" + tenantId;
        return AgentCard.builder()
                .name(name)
                .description(description)
                .version("1.0.0")
                .provider(new AgentProvider("LLMs Devs", "https://github.com"))
                .supportedInterfaces(List.of(
                        new AgentInterface(TransportProtocol.JSONRPC.asString(), tenantUrl)
                ))
                .capabilities(AgentCapabilities.builder()
                        .streaming(true)
                        .pushNotifications(false)
                        .extendedAgentCard(hasExtendedCard)
                        .build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(skills)
                .build();
    }

    private static AgentSkill buildSkill(String id, String name, String description, List<String> tags) {
        return AgentSkill.builder()
                .id(id)
                .name(name)
                .description(description)
                .tags(tags != null ? tags : List.of())
                .inputModes(List.of("text/plain"))
                .outputModes(List.of("text/plain"))
                .build();
    }
    private static String extractTextFromParts(List<Part<?>> parts) {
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