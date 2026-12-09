# Introduction

This project demonstrates how to integrate the [A2A Java SDK](https://github.com/a2aproject/a2a-java) into Spring Boot 4 by leveraging its JSON-RPC bindings.

## Reference
- [A2A Java SDK Quarkus Reference](https://github.com/a2aproject/a2a-java/tree/main/reference/jsonrpc)
- [A2A Java SDK for Spring Framework](https://github.com/goodfriend2ks/a2a-java-sdk-spring).

# a2a-server

Used as a library.

Run tests to understand how it works.

# Extended Agent Card

A specific agent card router is defined to resolve the public agent card and extended agent card.

# Multi-agent

A general agent card registry is defined for registering agent cards for the multiple tenants.

A specific agent card router is defined to resolve the agent card for each tenant.

BONUS: A2AServerMultiTenantAgentCardRouterConfig.resolveExtendedCard demonstrates how to secure the GetExtendedAgentCard endpoint.

NOTE: No agent cards are used during testing.

# Input Required

The "input required" mechanism is driven by transitioning a task into the `TASK_STATE_INPUT_REQUIRED` state using `AgentEmitter.requiresInput(...)` on the server, and having the client reply using the exact same `taskId` and `contextId`.

# Spring-ai-integration

An example application using `a2a-server` and Spring AI.

Use **[stream-source](https://github.com/spring-projects-experimental/stream-source)—an imperative stream-processing library built specifically for virtual threads—** to handle streaming responses.
>Project Reactor’s `Flux<T>` (returned by `ChatClient.stream()`) is an asynchronous, non-blocking (event-driven), functional stream type built upon the Reactive Streams specification.

Run tests to understand how it works.

Alternatively, run the application and then use a tool like Postman to perform testing:

1. Base URL: `POST http://127.0.0.1:8080`

2. Header:
- `Header: "A2A-Version: 1.0".`
- `"Accept: text/event-stream"`

3. Body:
```json
{
  "jsonrpc": "2.0",
  "id": "6e7bf51a-f364-42d7-a060-343da3cc4f43",
  "method": "SendStreamingMessage",
  "params": {
    "message": {
      "messageId": "messageId-1",
      "role": "ROLE_USER",
      "parts": [
        {
          "text": "Tell us a fun fact about the Python programming language."
        }
      ]
    }
  }
}
```
>Since `streaming` in `AgentCapabilities` is set to `true` (i.e., streaming is enabled), the method name in the request should be `SendStreamingMessage`. (If `streaming` is set to `false`, the method name should be `SendMessage`.)

# `Task not found (-32001)`

`DefaultRequestHandler.onMessageSend` is triggered by a ‘SendMessage’ JSONRPC request. It checks whether a `taskId` is provided in the request. If the `taskId` is `null` and `DefaultRequestHandler.authorizationRequired` is set to `true` (while `authorizationProvider` is also `null`), a `TaskNotFoundError` exception is thrown (see `DefaultRequestHandler.enforceCreate` for details).

By default, the property `a2a.authorization.required=true`—located in the `resources/META-INF/a2a-defaults.properties` file within the `server-common` module of the `a2a-java` project—sets `DefaultRequestHandler.authorizationRequired` to `true`. Since `DefaultRequestHandler.initConfig` always enforces this `true` value, it cannot be disabled through standard configuration. To address this, we have defined `SpringA2AConfigProvider`, which overrides the default CDI (Jakarta Contexts and Dependency Injection) behavior in `a2a-java`, allowing the value of `a2a.authorization.required` to be determined via configuration in `application.yml`. If the property is not defined in `application.yml`, the default setting from `a2a-defaults.properties` is used.

# Operational Authorization

The `authorizationProvider` (of type `TaskAuthorizationProvider`) verifies whether the request possesses the necessary operational authorization.
