package llms.devs.a2a.multitenant;

import jakarta.enterprise.inject.Instance;
import jakarta.servlet.http.HttpServletRequest;
import llms.devs.a2a.server.context.CallContextFactory;
import llms.devs.a2a.server.context.TenantServerCallContext;
import llms.devs.a2a.server.instance.SpringCdiInstanceBridge;
import org.a2aproject.sdk.server.multitenancy.AgentCardRouter;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;
import java.util.concurrent.Executor;

@Configuration
public class A2AServerMultiTenantAgentCardRouterConfig {
    /**
     * Routes public and extended AgentCard discovery requests by tenant ID.
     */
    //@Bean
    public AgentCardRouter agentCardRouter(
            CallContextFactory callContextFactory,
            Map<String, MultiTenantAgentCardConfig.TenantAgentDefinition> registry) {
        MultiTenantAgentCardConfig.TenantAgentDefinition fallback = registry.get("default");

        return new AgentCardRouter() {
            @Override
            public @Nullable AgentCard resolvePublicCard(@Nullable String tenant) {
                String key = (tenant == null || tenant.isBlank()) ? "default" : tenant;
                MultiTenantAgentCardConfig.TenantAgentDefinition def = registry.getOrDefault(key, fallback);
                return def != null ? def.publicCard() : null;
            }

            @Override
            public @Nullable AgentCard resolveExtendedCard(@Nullable String tenant) {
                String key = (tenant == null || tenant.isBlank()) ? "default" : tenant;
                MultiTenantAgentCardConfig.TenantAgentDefinition def = registry.getOrDefault(key, fallback);
                if (def == null) return null;

                var attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
                if (attrs == null) {
                    throw new IllegalStateException("No active HTTP request bound to current thread");
                }

                HttpServletRequest request = attrs.getRequest();
                Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

                TenantServerCallContext context = callContextFactory.build(
                        request,
                        authentication,
                        null,
                        tenant
                );

                if (!context.getUser().isAuthenticated()) {
                    throw new IllegalAccessError("%s is not authenticated to access its extended agent card.".formatted(tenant)) ;
                }

                // Return extendedCard if configured; otherwise fall back to publicCard
                return def.extendedCard() != null ? def.extendedCard() : def.publicCard();
            }
        };
    }

    @Bean
    JSONRPCHandler jsonrpcHandler(
            Map<String, MultiTenantAgentCardConfig.TenantAgentDefinition> registry,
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
