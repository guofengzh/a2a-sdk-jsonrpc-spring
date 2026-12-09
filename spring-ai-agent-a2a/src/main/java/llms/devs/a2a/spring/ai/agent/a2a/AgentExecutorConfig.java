package llms.devs.a2a.spring.ai.agent.a2a;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.TextPart;
import org.jspecify.annotations.NonNull;
import org.springframework.ai.agent.*;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;

import java.util.List;
import java.util.Map;

@Configuration
public class AgentExecutorConfig {
    @Bean
    public AgentExecutor agentExecutor() {
        Agent<List<Part<?>>, List<Artifact>> agent = new AbstractAgent<List<Part<?>>, List<Artifact>>(
                "name",
                "description",
                new ParameterizedTypeReference<List<Part<?>>>() {},
                new ParameterizedTypeReference<List<Artifact>>() {},
                Map.of(),
                ExecutionPipeline.builder().build()) {
            @Override
            protected @NonNull List<Artifact> execute(@NonNull List<Part<?>> input, @NonNull ExecutionContext context) {
                Artifact artifact1 = Artifact.builder()
                        .artifactId("artifactId-1")
                        .name("name-1")
                        .description("This is a test artifact1")
                        .parts(List.of(new TextPart("Hello, World!")))
                        .metadata(Map.of())
                        .build();
                Artifact artifact2 = Artifact.builder()
                        .artifactId("artifactId-2")
                        .name("name-2")
                        .description("This is a test artifact2")
                        .parts(List.of(new TextPart("Hello, Universe!")))
                        .metadata(Map.of())
                        .build();
                return List.of(artifact1, artifact2);
            }

        };
        return new AgentExecutorAdapter(agent);
    }
}
