package llms.devs.a2a.server.context;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;

@FunctionalInterface
public interface CallContextFactory {
    /**
     * Build the {@link org.a2aproject.sdk.server.ServerCallContext} based on request context
     *
     * @param request           the current HTTP servlet request
     * @param authentication    the request security authentication
     * @param jsonRpcMethodName the A2A method, see {@link org.a2aproject.sdk.spec.A2AMethods}
     * @return the server call context for current tenant, {@link TenantServerCallContext}
     */
    TenantServerCallContext build(
            @NonNull HttpServletRequest request,
            @Nullable Authentication authentication,
            @Nullable String jsonRpcMethodName,
            @Nullable String tenant
    );
}
