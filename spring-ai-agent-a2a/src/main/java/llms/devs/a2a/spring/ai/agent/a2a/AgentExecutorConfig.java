package llms.devs.a2a.spring.ai.agent.a2a;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentExecutorConfig {
    public AgentExecutor agentExecutor() {

        return new AgentExecutorAdapter(agent);
    }
}
