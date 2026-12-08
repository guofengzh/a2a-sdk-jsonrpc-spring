package llms.devs.a2a.extendedagentcard;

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
    @PublicAgentCard
    public AgentCard publicAgentCard() {
        String agentUrl = "http://localhost:" + port;

        // 1. Set extendedAgentCard(true) in capabilities so clients know they can fetch more after auth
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

        return AgentCard.builder()
                .name("Spring AI Streaming Agent")
                .description("Public agent card with basic capabilities.")
                .version("1.0.0")
                .provider(new AgentProvider("LLMs Devs", "https://github.com"))
                .supportedInterfaces(List.of(
                        new AgentInterface(TransportProtocol.JSONRPC.asString(), agentUrl)
                ))
                .capabilities(capabilities)
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(publicSkill))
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
