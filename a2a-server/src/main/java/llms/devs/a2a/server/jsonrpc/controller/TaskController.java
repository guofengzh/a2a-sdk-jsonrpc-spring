package llms.devs.a2a.server.jsonrpc.controller;

import jakarta.servlet.http.HttpServletRequest;
import llms.devs.a2a.server.context.CallContextFactory;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.CancelTaskParams;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskNotCancelableError;
import org.a2aproject.sdk.spec.TaskNotFoundError;
import org.a2aproject.sdk.spec.TaskQueryParams;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST controller for A2A task operations with multi-tenant support.
 */
@RestController
public class TaskController {

	private static final Logger logger = LoggerFactory.getLogger(TaskController.class);

	private final RequestHandler requestHandler;
	private final CallContextFactory callContextFactory;

	public TaskController(RequestHandler requestHandler, CallContextFactory callContextFactory) {
		this.requestHandler = requestHandler;
		this.callContextFactory = callContextFactory;
	}

	/**
	 * Returns task status and results for both default and tenant-scoped endpoints.
	 */
	@GetMapping(
			path = {"/tasks/{taskId}", "/{tenant}/tasks/{taskId}"},
			produces = MediaType.APPLICATION_JSON_VALUE
	)
	public Task getTask(
			@NonNull HttpServletRequest httpServletRequest,
			@Nullable Authentication authentication,
			@PathVariable(required = false) String tenant,
			@PathVariable String taskId
	) throws A2AError {
		logger.info("Getting task: {} (tenant: {})", taskId, tenant);

		try {
			ServerCallContext context = callContextFactory.build(
					httpServletRequest, authentication, "tasks/get", tenant
			);
			TaskQueryParams params = new TaskQueryParams(taskId, null, tenant);

			Task task = this.requestHandler.onGetTask(params, context);
			logger.debug("Task retrieved: {} - state: {}", taskId, task.status().state());
			return task;
		} catch (A2AError e) {
			logger.error("Error getting task: {} (tenant: {})", taskId, tenant, e);
			throw e;
		} catch (Exception e) {
			logger.error("Unexpected error getting task: {} (tenant: {})", taskId, tenant, e);
			throw new A2AError(-32603, "Internal error: " + e.getMessage(), Map.of());
		}
	}

	/**
	 * Cancels a running task for both default and tenant-scoped endpoints.
	 */
	@PostMapping(
			path = {"/tasks/{taskId}/cancel", "/{tenant}/tasks/{taskId}/cancel"},
			produces = MediaType.APPLICATION_JSON_VALUE
	)
	public Task cancelTask(
			@NonNull HttpServletRequest httpServletRequest,
			@Nullable Authentication authentication,
			@PathVariable(required = false) String tenant,
			@PathVariable String taskId
	) throws A2AError {
		logger.info("Cancelling task: {} (tenant: {})", taskId, tenant);

		try {
			ServerCallContext context = callContextFactory.build(
					httpServletRequest, authentication, "tasks/cancel", tenant
			);
			CancelTaskParams params = CancelTaskParams.builder().id(taskId).tenant(tenant).build();

			Task task = this.requestHandler.onCancelTask(params, context);
			logger.debug("Task cancelled: {} (tenant: {})", taskId, tenant);
			return task;
		} catch (A2AError e) {
			logger.error("Error cancelling task: {} (tenant: {})", taskId, tenant, e);
			throw e;
		} catch (Exception e) {
			logger.error("Unexpected error cancelling task: {} (tenant: {})", taskId, tenant, e);
			throw new A2AError(-32603, "Internal error: " + e.getMessage(), Map.of());
		}
	}

	/**
	 * Maps A2A protocol errors to appropriate HTTP status codes and structured error bodies.
	 */
	@ExceptionHandler(A2AError.class)
	public ResponseEntity<Map<String, Object>> handleA2AError(A2AError error) {
		HttpStatus status = switch (error) {
			case TaskNotFoundError ignored -> HttpStatus.NOT_FOUND;
			case TaskNotCancelableError ignored -> HttpStatus.CONFLICT;
			default -> HttpStatus.INTERNAL_SERVER_ERROR;
		};

		return ResponseEntity.status(status)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of(
						"code", error.getCode(),
						"message", error.getMessage() != null ? error.getMessage() : "A2A error"
				));
	}
}