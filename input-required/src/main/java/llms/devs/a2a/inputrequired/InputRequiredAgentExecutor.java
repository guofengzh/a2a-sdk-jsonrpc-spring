package llms.devs.a2a.inputrequired;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TextPart;

import java.util.List;
import java.util.stream.Collectors;

public class InputRequiredAgentExecutor implements AgentExecutor {

    @Override
    public void execute(RequestContext context, AgentEmitter agentEmitter) {
        Task existingTask = context.getTask();

        if (existingTask == null) {
            // --- TURN 1: Start task and pause for input ---
            agentEmitter.submit();
            agentEmitter.startWork();

            Message prompt = A2A.createAgentTextMessage(
                    "Hello! Before I finish, what is your name?",
                    context.getContextId(),
                    context.getTaskId()
            );

            // Emits TaskStatusUpdateEvent(INPUT_REQUIRED) and closes SSE Stream #1
            agentEmitter.requiresInput(prompt);
        } else {
            // --- TURN 2: Client resumed task with input ---
            agentEmitter.startWork();

            String userInput = extractText(context.getMessage());
            String result = "Welcome, " + userInput + "! Your task is now complete.";

            agentEmitter.addArtifact(List.of(new TextPart(result)));

            // Emits TaskArtifactUpdateEvent + TaskStatusUpdateEvent(COMPLETED) and closes SSE Stream #2
            agentEmitter.complete();
        }
    }

    @Override
    public void cancel(RequestContext context, AgentEmitter agentEmitter) {
        agentEmitter.cancel();
    }

    private String extractText(Message message) {
        if (message == null || message.parts() == null) {
            return "";
        }
        return message.parts().stream()
                .filter(TextPart.class::isInstance)
                .map(p -> ((TextPart) p).text())
                .collect(Collectors.joining(" "));
    }
}
