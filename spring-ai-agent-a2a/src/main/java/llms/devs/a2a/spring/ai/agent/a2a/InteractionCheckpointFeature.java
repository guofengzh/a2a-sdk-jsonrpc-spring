package llms.devs.a2a.spring.ai.agent.a2a;

import org.springframework.ai.agent.AgentLifecycleHook;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import tools.jackson.databind.JsonNode;

/**
 * Reusable Feature that automatically saves a nested ResumeState snapshot whenever
 * any agent throws InteractionRequiredException.
 */
public class InteractionCheckpointFeature implements Feature, AgentLifecycleHook {

    private final CheckpointStore checkpointStore;

    public InteractionCheckpointFeature(CheckpointStore checkpointStore) {
        this.checkpointStore = checkpointStore;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installHook(this);
        pipeline.resumable();
    }

    @Override
    public void onAgentInterruption(InteractionRequiredException interruption, ExecutionContext context) {
        // Only snapshot once at the innermost agent where the interruption originated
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

        // Walk up the parent chain (e.g., "delegate/" -> root "")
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

        this.checkpointStore.save(current.getRunId(), state);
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
