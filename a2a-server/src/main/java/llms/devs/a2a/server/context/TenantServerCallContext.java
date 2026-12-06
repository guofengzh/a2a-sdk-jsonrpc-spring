package llms.devs.a2a.server.context;

import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.User;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class TenantServerCallContext extends ServerCallContext {
    private final String tenantId;

    public TenantServerCallContext(
            @NonNull User user,
            @NonNull  Map<String, Object> state,
            @NonNull  Set<String> requestedExtensions,
            @NonNull  String tenant
    ) {
        super(user, new HashMap<>(state), requestedExtensions);
        this.tenantId = tenant;
    }

    public TenantServerCallContext(
            @NonNull User user,
            @NonNull Map<String, Object> state,
            @NonNull Set<String> requestedExtensions,
            @Nullable String requestedProtocolVersion,
            @NonNull String tenant
    ) {
        super(user, new HashMap<>(state), requestedExtensions, requestedProtocolVersion);
        this.tenantId = tenant;
    }

    public String getTenantId() {
        return tenantId;
    }
}
