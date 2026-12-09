package llms.devs.a2a.spring.ai.agent.a2a;

import io.spring.streamsource.Source;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.spec.*;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.*;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
public class SpringAIAgentA2AAgentIntTest {

    @Value("${server.port}")
    private int port;

    @Test
    public void testSendMessage() throws Exception {

        A2ACardResolver resolver = A2ACardResolver.builder()
                .baseUrl("http://localhost:" + port)
                .httpClient(new JdkA2AHttpClient())
                .build();
        AgentCard card = resolver.getAgentCard();

        Agent<String, String> agent = A2ARemoteAgent.builder(card)
                .inputType(String.class)
                .outputConverter(String.class, (artifacts, ctx) -> artifacts.get(0).toString())
                .build();

        int n = 0;
        String format = "%d: %s";
        try (AgentRun<String> run = agent.run("Weather in Paris?")) {
            Source<AgentEvent> events = run.events();
            while (events.receiveNext()) {
                n++;
                AgentEvent event = events.next();
                System.out.println(format.formatted(n, event.toString()));
                if (event instanceof AgentLifecycleEvent.AgentCompletedEvent e) {
                    System.out.print("***: " + format.formatted(n, e.output().toString()));
                }
            }
        }
    }
}
