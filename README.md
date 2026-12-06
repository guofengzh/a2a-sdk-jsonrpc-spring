# Introduction

This project demonstrates how to integrate the [A2A Java SDK](https://github.com/a2aproject/a2a-java) into Spring Boot 4 by leveraging its JSON-RPC bindings. For production use, please refer to the [spring-ai-a2a](https://github.com/spring-ai-community/spring-ai-a2a) project from the Spring AI community.

## Reference
- [A2A Java SDK Quarkus Reference](https://github.com/a2aproject/a2a-java/tree/main/reference/jsonrpc)
- [A2A Java SDK for Spring Framework](https://github.com/goodfriend2ks/a2a-java-sdk-spring).

## Basic

Base URL: `POST http://127.0.0.1:8080`

Header: 
- `Header: "A2A-Version: 1.0".`
- `"Accept: text/event-stream"`

Body:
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
          "text": "Can you check systems?"
        }
      ]
    }
  }
}
```
>If `streaming` in `AgentCapabilities` is set to `false`, then `method` should be set to `SendMessage` rather than `SendStreamingMessage`.

# a2a-server

Used as a library.

Run tests to understand how it works.

# spring-ai-integration

A library for integrating Spring AI into `a2a-server`. 

Using [stream-source](https://github.com/spring-projects-experimental/stream-source) to handle streaming responses.

Under development.

Run tests to understand how it works.

# TODO

`GetExtendedAgentCard` RPC operation.

# `Task not found (-32001)`

`DefaultRequestHandler.onMessageSend` is triggered by a ‘SendMessage’ JSONRPC request. It checks whether a `taskId` is provided in the request. If the `taskId` is `null` and `DefaultRequestHandler.authorizationRequired` is set to `true` (while `authorizationProvider` is also `null`), a `TaskNotFoundError` exception is thrown (see `DefaultRequestHandler.enforceCreate` for details).

By default, the property `a2a.authorization.required=true`—located in the `resources/META-INF/a2a-defaults.properties` file within the `server-common` module of the `a2a-java` project—sets `DefaultRequestHandler.authorizationRequired` to `true`. Since `DefaultRequestHandler.initConfig` always enforces this `true` value, it cannot be disabled through standard configuration. To address this, we have defined `SpringA2AConfigProvider`, which overrides the default CDI (Jakarta Contexts and Dependency Injection) behavior in `a2a-java`, allowing the value of `a2a.authorization.required` to be determined via configuration in `application.yml`. If the property is not defined in `application.yml`, the default setting from `a2a-defaults.properties` is used.

# Operational Authorization

The `authorizationProvider` (of type `TaskAuthorizationProvider`) verifies whether the request possesses the necessary operational authorization.
