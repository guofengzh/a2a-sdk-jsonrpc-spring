package llms.devs.a2a.server;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentSkill;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
@Import({AgentCardConfig.class})
public class ExtendedAgentCardTest {

    @Value("${server.port}")
    private int port;

    @Test
    public void testGetExtendedAgentCard() throws Exception {
        String baseUrl = "http://localhost:" + port;

        // 1. Fetch the public AgentCard from /.well-known/agent-card.json
        AgentCard publicCard = A2A.getAgentCard(baseUrl);

        assertNotNull(publicCard);
        assertEquals("Spring AI Streaming Agent", publicCard.name());
        assertTrue(Boolean.TRUE.equals(publicCard.capabilities().extendedAgentCard()),
                "Public card must advertise extendedAgentCard=true");
        assertEquals(1, publicCard.skills().size(),
                "Public card should only expose the public skill");
        assertEquals("general_assistant", publicCard.skills().get(0).id());

        // 2. Build an A2A Client and request the extended AgentCard via JSON-RPC
        try (Client client = Client.builder(publicCard)
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .build()) {

            AgentCard extendedCard = client.getExtendedAgentCard();

            assertNotNull(extendedCard);
            assertEquals("Spring AI Streaming Agent (Extended)", extendedCard.name());
            assertEquals(2, extendedCard.skills().size(),
                    "Extended card should expose both public and privileged skills");

            boolean hasAdminSkill = extendedCard.skills().stream()
                    .map(AgentSkill::id)
                    .anyMatch("internal_data_analysis"::equals);
            assertTrue(hasAdminSkill, "Extended card should contain 'internal_data_analysis'");

            System.out.println("Public skills: " + publicCard.skills().stream().map(AgentSkill::id).toList());
            System.out.println("Extended skills: " + extendedCard.skills().stream().map(AgentSkill::id).toList());
        }
    }
}
