package llms.devs.a2a.spring.ai.agent.a2a;

import org.springframework.ai.agent.AgentLifecycleHook;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;
import tools.jackson.databind.JsonNode;

/**
 * Single Feature composing CheckpointFeature (for snapshot restoration/cleanup)
 * with an AgentLifecycleHook (for snapshotting on InteractionRequiredException).
 */
public class ResumableCheckpointFeature implements Feature, AgentLifecycleHook {

    private final CheckpointStore store;
    private final CheckpointFeature delegate;

    public ResumableCheckpointFeature() {
        this(new InMemoryCheckpointStore());
    }

    public ResumableCheckpointFeature(CheckpointStore checkpointStore) {
        this.store = checkpointStore;
        this.delegate = new CheckpointFeature(checkpointStore);
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        // Installs CheckpointFeature once (RunHook, TurnHook, NodeInterceptor)
        this.delegate.install(pipeline);
        // Installs this AgentLifecycleHook once (does NOT implement RunHook, so onRunStart runs once!)
        pipeline.installHook(this);
    }

    @Override
    public void onAgentInterruption(InteractionRequiredException interruption, ExecutionContext context) {
        if (!interruption.getPath().equals(context.getPath())) {
            return;
        }

        ExecutionContext current = context;
        ResumeState state = ResumeState.forLeaf(
                stepName(current),
                current.getConversation().toSerializedForm(current.getJsonMapper()),
                current.getStorage().toSerializedForm(),
                current.getUsage(),
                serializedInput(current)
        );

        while (current.getParent() != null) {
            String childName = stepName(current);
            current = current.getParent();
            state = ResumeState.forNonLeaf(
                    childName,
                    current.getConversation().toSerializedForm(current.getJsonMapper()),
                    current.getStorage().toSerializedForm(),
                    state,
                    current.getUsage(),
                    serializedInput(current)
            );
        }

        this.store.save(current.getRunId(), state);
    }

    private static String stepName(ExecutionContext context) {
        String path = context.getPath();
        if (path.isEmpty()) {
            return "root";
        }
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    private static JsonNode serializedInput(ExecutionContext context) {
        Object input = context.getInputValue();
        return (input != null)
                ? context.getJsonMapper().valueToTree(input)
                : context.getJsonMapper().nullNode();
    }
}
