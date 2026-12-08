package llms.devs.a2a.server;

import org.a2aproject.sdk.server.ExtendedAgentCard;
import org.a2aproject.sdk.server.PublicAgentCard;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentProvider;
import org.a2aproject.sdk.spec.AgentSkill;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.List;

@Configuration
public class AgentCardConfig {

    @Value("${server.port:8080}")
    private int port;

    @Bean
    @Primary
    @PublicAgentCard // Marks this card for public discovery at /.well-known/agent-card.json
    public AgentCard publicAgentCard() {
        String agentUrl = "http://localhost:" + port;

        // 1. Define provider metadata
        AgentProvider provider = new AgentProvider("LLMs Devs", "https://github.com");

        // 2. Enable SSE streaming and state history capabilities
        AgentCapabilities capabilities = AgentCapabilities.builder()
                .streaming(true)
                .pushNotifications(false)
                .extendedAgentCard(true)
                .build();

        // 3. Define custom agent skills with tags and example prompts
        AgentSkill generalChatSkill = AgentSkill.builder()
                .id("general_assistant")
                .name("General AI Assistant")
                .description("Answers questions, generates creative text, and explains technical topics via Spring AI.")
                .tags(List.of("chat", "llm", "streaming", "spring-ai"))
                .examples(List.of(
                        "Tell me a joke.",
                        "Write a detailed essay about the history of computing."
                ))
                .inputModes(List.of("text/plain"))
                .outputModes(List.of("text/plain"))
                .build();

        // 4. Assemble the complete AgentCard
        return AgentCard.builder()
                .name("Spring AI Streaming Agent")
                .description("A Spring Boot A2A server powered by Spring AI ChatClient with real-time SSE streaming.")
                .version("1.0.0")
                .provider(provider)
                .documentationUrl(agentUrl + "/docs")
                .supportedInterfaces(List.of(
                        new AgentInterface(TransportProtocol.JSONRPC.asString(), agentUrl)
                ))
                .capabilities(capabilities)
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(generalChatSkill))
                .build();
    }

    @Bean
    @ExtendedAgentCard
    public AgentCard extendedAgentCard() {
        String agentUrl = "http://localhost:" + port;

        AgentCapabilities capabilities = AgentCapabilities.builder()
                .streaming(true)
                .pushNotifications(false)
                .extendedAgentCard(true)
                .build();

        AgentSkill publicSkill = AgentSkill.builder()
                .id("general_assistant")
                .name("General AI Assistant")
                .description("Answers general questions via Spring AI.")
                .tags(List.of("chat", "public"))
                .inputModes(List.of("text/plain"))
                .outputModes(List.of("text/plain"))
                .build();

        // 2. Additional privileged skill exposed only to authenticated callers
        AgentSkill adminAnalysisSkill = AgentSkill.builder()
                .id("internal_data_analysis")
                .name("Internal Data Analysis")
                .description("Queries internal databases and generates confidential reports.")
                .tags(List.of("admin", "analytics", "authenticated"))
                .inputModes(List.of("text/plain", "application/json"))
                .outputModes(List.of("text/plain", "application/json"))
                .build();

        return AgentCard.builder()
                .name("Spring AI Streaming Agent (Extended)")
                .description("Full agent card with privileged skills for authenticated partners.")
                .version("1.0.0")
                .provider(new AgentProvider("LLMs Devs", "https://github.com"))
                .supportedInterfaces(List.of(
                        new AgentInterface(TransportProtocol.JSONRPC.asString(), agentUrl)
                ))
                .capabilities(capabilities)
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(publicSkill, adminAnalysisSkill))
                .build();
    }
}
