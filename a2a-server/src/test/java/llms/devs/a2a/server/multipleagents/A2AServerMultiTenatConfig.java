package llms.devs.a2a.server.multipleagents;

import jakarta.enterprise.inject.Instance;
import llms.devs.a2a.server.instance.SpringCdiInstanceBridge;
import org.a2aproject.sdk.server.multitenancy.AgentCardRouter;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.Map;
import java.util.concurrent.Executor;

@TestConfiguration
public class A2AServerMultiTenatConfig {
    /**
     * Routes public and extended AgentCard discovery requests by tenant ID.
     */
    @Bean
    public AgentCardRouter agentCardRouter(Map<String, MultiTenantAgentConfig.TenantAgentDefinition> registry) {
        MultiTenantAgentConfig.TenantAgentDefinition fallback = registry.get("default");

        return new AgentCardRouter() {
            @Override
            public @Nullable AgentCard resolvePublicCard(@Nullable String tenant) {
                String key = (tenant == null || tenant.isBlank()) ? "default" : tenant;
                MultiTenantAgentConfig.TenantAgentDefinition def = registry.getOrDefault(key, fallback);
                return def != null ? def.publicCard() : null;
            }

            @Override
            public @Nullable AgentCard resolveExtendedCard(@Nullable String tenant) {
                String key = (tenant == null || tenant.isBlank()) ? "default" : tenant;
                MultiTenantAgentConfig.TenantAgentDefinition def = registry.getOrDefault(key, fallback);
                if (def == null) return null;
                // Return extendedCard if configured; otherwise fall back to publicCard
                return def.extendedCard() != null ? def.extendedCard() : def.publicCard();
            }
        };
    }

    @Bean
    JSONRPCHandler jsonrpcHandler(
            Map<String, MultiTenantAgentConfig.TenantAgentDefinition> registry,
            RequestHandler requestHandler,
            @Qualifier("a2aInternal") Executor executor,
            ObjectProvider<AgentCardRouter> agentCardRouterProvider
    ) {
        var defaultDef = registry.get("default");
        Instance<AgentCard> agentCardInstance = SpringCdiInstanceBridge.ofSingle(
                defaultDef != null ? defaultDef.publicCard() : null
        );
        Instance<AgentCard> extendedAgentCardInstance = SpringCdiInstanceBridge.ofSingle(
                defaultDef != null ? defaultDef.extendedCard() : null
        );
        Instance<AgentCardRouter> agentCardRouterInstance = new SpringCdiInstanceBridge<>(agentCardRouterProvider);

        return new JSONRPCHandler(
                agentCardInstance,
                extendedAgentCardInstance,
                requestHandler,
                executor,
                agentCardRouterInstance
        );
    }
}
