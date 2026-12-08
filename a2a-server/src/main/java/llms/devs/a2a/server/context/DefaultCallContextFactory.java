package llms.devs.a2a.server.context;

import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class DefaultCallContextFactory implements CallContextFactory {
    @Override
    public TenantServerCallContext build(
            @NonNull HttpServletRequest request,
            @Nullable Authentication authentication,
            @Nullable String jsonRpcMethodName,
            @Nullable String tenant
    ) {
        var user = getUser(authentication);

        var headerNames = Collections.list(request.getHeaderNames());
        var headers = new java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        for (var headerName : headerNames) {
            var values = request.getHeaders(headerName);
            headers.put(
                    headerName,
                    values == null ? "" : String.join(",", Collections.list(values))
            );
        }

        // https://github.com
        var state = Map.<String, Object>of(
                JSONRPCContextKeys.HEADERS_KEY, headers,
                JSONRPCContextKeys.TENANT_KEY, tenant == null ? "" : tenant,
                ServerCallContext.TRANSPORT_KEY, TransportProtocol.JSONRPC
        );

        // Extract requested protocol version from X-A2A-Version header
        var requestedVersion = request.getHeader(A2AHeaders.A2A_VERSION);

        // Extract requested extensions from X-A2A-Extensions header and load A2AExtensions
        var extensionHeaders = request.getHeaders(A2AHeaders.A2A_EXTENSIONS);
        var requestedExtensions = A2AExtensions.getRequestedExtensions(
                extensionHeaders == null ? Collections.emptyList() : Collections.list(extensionHeaders)
        );

        return new TenantServerCallContext(
                user,
                state,
                requestedExtensions,
                requestedVersion,
                tenant == null ? "" : tenant
        );
    }

    private User getUser(@Nullable Authentication authentication) {
        if (authentication == null
                || authentication.getPrincipal() == null
                || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated()) {
            return UnauthenticatedUser.INSTANCE;
        }

        return new User() {
            @Override
            public boolean isAuthenticated() {
                return true;
            }

            @Override
            @NullMarked
            public String getUsername() {
                return authentication.getName();
            }
        };
    }
}
