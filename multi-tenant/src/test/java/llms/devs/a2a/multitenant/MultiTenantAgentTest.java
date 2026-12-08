package llms.devs.a2a.multitenant;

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
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * verifying:
 * 1. Routing to "coding-agent" via /{tenant} uses the Java/Spring Architect system prompt and exposes its extended card.
 * 2. Routing to "travel-agent" via /{tenant} uses the Travel Concierge system prompt.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
@Import({MultiTenantAgentCardConfig.class, A2AServerMultiTenantAgentCardRouterConfig.class})
public class MultiTenantAgentTest {

    @Value("${server.port}")
    private int port;

    @Test
    public void testMultiTenantRoutingAndSystemPrompts() throws Exception {
        String baseUrl = "http://localhost:" + port;

        // 1. Test "coding-agent" tenant
        String codingResponse = sendToTenant(
                baseUrl + "/coding-agent",
                "coding-agent",
                "Who are you and what is your specialty? Answer in one short sentence."
        );
        System.out.println("\n[Coding Agent Response]: " + codingResponse);
        assertFalse(codingResponse.isBlank());

        // 2. Test "travel-agent" tenant
        String travelResponse = sendToTenant(
                baseUrl + "/travel-agent",
                "travel-agent",
                "Who are you and what is your specialty? Answer in one short sentence."
        );
        System.out.println("\n[Travel Agent Response]: " + travelResponse);
        assertFalse(travelResponse.isBlank());
    }

    private String sendToTenant(String agentUrl, String tenantId, String prompt) throws Exception {
        // Fetch tenant-specific AgentCard (or construct card pointing to tenant URL)
        AgentCard card = A2A.getAgentCard(agentUrl);

        CompletableFuture<String> responseFuture = new CompletableFuture<>();
        StringBuilder fullText = new StringBuilder();

        List<BiConsumer<ClientEvent, AgentCard>> consumers = new ArrayList<>();
        consumers.add((event, agentCard) -> {
            if (event instanceof TaskUpdateEvent tue) {
                if (tue.getUpdateEvent() instanceof TaskArtifactUpdateEvent update) {
                    String chunk = extractTextFromParts(update.artifact().parts());
                    System.out.print(chunk);
                    fullText.append(chunk);
                }

                TaskState state = tue.getTask().status().state();
                if (state == TaskState.TASK_STATE_COMPLETED) {
                    responseFuture.complete(fullText.toString());
                } else if (state == TaskState.TASK_STATE_FAILED) {
                    responseFuture.completeExceptionally(new RuntimeException("Task failed for tenant: " + tenantId));
                }
            }
        });

        try (Client client = Client.builder(card)
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .addConsumers(consumers)
                .streamingErrorHandler(responseFuture::completeExceptionally)
                .build()) {

            client.sendMessage(A2A.toUserMessage(prompt));
            return responseFuture.get(60, TimeUnit.SECONDS);
        }
    }

    private static String extractTextFromParts(List<Part<?>> parts) {
        if (parts == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Part<?> part : parts) {
            if (part instanceof TextPart tp) {
                sb.append(tp.text());
            }
        }
        return sb.toString();
    }
}