package llms.devs.a2a.server.context;

import org.a2aproject.sdk.common.A2AHeaders;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.server.auth.User;

import org.a2aproject.sdk.server.extensions.A2AExtensions;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.a2aproject.sdk.transport.jsonrpc.context.JSONRPCContextKeys;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ServerWebExchange;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class DefaultCallContextFactory implements CallContextFactory {
    @Override
    public TenantServerCallContext build(
            @NonNull ServerWebExchange exchange,
            @Nullable Authentication authentication,
            @Nullable String jsonRpcMethodName,
            @Nullable String tenant
    ) {
        var user = getUser(authentication);
        var requestHeaders = exchange.getRequest().getHeaders();

        var headers = new HashMap<String, String>(requestHeaders.size(), 1.0F);
        for (var requestHeader : requestHeaders.toSingleValueMap().entrySet()) {
            headers.put(
                    requestHeader.getKey(),
                    requestHeader.getValue().isEmpty() ? "" : requestHeader.getValue()
            );
        }

        // https://github.com/a2aproject/a2a-java/blob/main/reference/jsonrpc/src/main/java/org/a2aproject/sdk/server/apps/quarkus/A2AServerRoutes.java#L555
        var state = Map.<String, Object>of(
                JSONRPCContextKeys.HEADERS_KEY, headers,
                JSONRPCContextKeys.TENANT_KEY, tenant == null ? "" : tenant,
                ServerCallContext.TRANSPORT_KEY, TransportProtocol.JSONRPC
        );

        // Extract requested protocol version from X-A2A-Version header
        var requestedVersion = requestHeaders.getFirst(A2AHeaders.A2A_VERSION);

        // Extract requested extensions from X-A2A-Extensions header and load A2AExtensions
        var extensionHeaderValues = requestHeaders.get(A2AHeaders.A2A_EXTENSIONS);
        var requestedExtensions = A2AExtensions.getRequestedExtensions(
                extensionHeaderValues == null ? Collections.emptyList() : extensionHeaderValues
        );

        return new TenantServerCallContext(
                user,
                state,
                requestedExtensions,
                requestedVersion,
                tenant == null ? "" : tenant
        );
    }

    private User getUser(Authentication authentication) {
        if (authentication == null || authentication.getPrincipal() == null) {
            return UnauthenticatedUser.INSTANCE;
        }

        return new User() {
            @Override
            public boolean isAuthenticated() {
                return authentication.isAuthenticated();
            }

            @Override
            @NullMarked
            public String getUsername() {
                return authentication.getName();
            }
        };
    }
}
