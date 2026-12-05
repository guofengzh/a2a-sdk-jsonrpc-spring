/*
 * Copyright 2025-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package llms.devs.a2a.server.jsonrpc.controller;

import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.CancelTaskParams;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskQueryParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

/**
 * REST controller for A2A task operations.
 *
 * @author Ilayaperumal Gopinathan
 * @author Christian Tzolov
 * @since 0.1.0
 */
@RestController
@RequestMapping("/tasks")
public class TaskController {

	private static final Logger logger = LoggerFactory.getLogger(TaskController.class);

	private final RequestHandler requestHandler;

	public TaskController(RequestHandler requestHandler) {
		this.requestHandler = requestHandler;
	}

	/**
	 * Returns task status and results.
	 */
	@GetMapping(path = "/{taskId}", produces = MediaType.APPLICATION_JSON_VALUE)
	public Task getTask(@PathVariable String taskId) throws A2AError {
		logger.info("Getting task: {}", taskId);

		try {
			ServerCallContext context = new ServerCallContext(null, Map.of(), Set.of());
			TaskQueryParams params = new TaskQueryParams(taskId);

			Task task = this.requestHandler.onGetTask(params, context);
			logger.debug("Task retrieved: {} - state: {}", taskId, task.status().state());
			return task;
		}
		catch (A2AError e) {
			logger.error("Error getting task: {}", taskId, e);
			throw e;
		}
		catch (Exception e) {
			logger.error("Unexpected error getting task: {}", taskId, e);
			throw new A2AError(-32603, "Internal error: " + e.getMessage(), null);
		}
	}

	/**
	 * Cancels a running task.
	 */
	@PostMapping(path = "/{taskId}/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
	public Task cancelTask(@PathVariable String taskId) throws A2AError {
		logger.info("Cancelling task: {}", taskId);

		try {
			ServerCallContext context = new ServerCallContext(null, Map.of(), Set.of());
			CancelTaskParams params = new CancelTaskParams(taskId);

			Task task = this.requestHandler.onCancelTask(params, context);
			logger.debug("Task cancelled: {}", taskId);
			return task;
		}
		catch (A2AError e) {
			logger.error("Error cancelling task: {}", taskId, e);
			throw e;
		}
		catch (Exception e) {
			logger.error("Unexpected error cancelling task: {}", taskId, e);
			throw new A2AError(-32603, "Internal error: " + e.getMessage(), null);
		}
	}

}
