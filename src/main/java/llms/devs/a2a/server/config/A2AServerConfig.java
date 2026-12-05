package llms.devs.a2a.server.config;

import java.util.concurrent.Executor;

import llms.devs.a2a.server.context.CallContextFactory;
import llms.devs.a2a.server.context.DefaultCallContextFactory;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.a2aproject.sdk.server.config.DefaultValuesConfigProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.events.QueueManager;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.server.tasks.*;
import org.a2aproject.sdk.spec.*;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class A2AServerConfig {

	private static final Logger logger = LoggerFactory.getLogger(A2AServerConfig.class);

	@Bean
	public TaskStore taskStore() {
		return new InMemoryTaskStore();
	}

	@Bean
	public MainEventBus mainEventBus() {
		return new MainEventBus();
	}

	@Bean
	QueueManager queueManager(TaskStore taskStore, MainEventBus mainEventBus) {
		return new InMemoryQueueManager((TaskStateProvider) taskStore, mainEventBus);
	}

	@Bean
	public PushNotificationConfigStore pushNotificationConfigStore() {
		return new InMemoryPushNotificationConfigStore();
	}

	@Bean
	public PushNotificationSender pushNotificationSender(PushNotificationConfigStore pushNotificationConfigStore) {
		return new BasePushNotificationSender(pushNotificationConfigStore, PushNotificationUrlValidator.ALLOW_ALL);
	}

	@Bean
	DefaultValuesConfigProvider defaultValuesConfigProvider() {
		return new DefaultValuesConfigProvider();
	}

	@Bean
    public A2AConfigProvider configProvider(Environment environment,
											DefaultValuesConfigProvider defaultValuesConfigProvider) {
		return new SpringA2AConfigProvider(environment, defaultValuesConfigProvider);
	}

	@Bean
	public MainEventBusProcessor mainEventBusProcessor(MainEventBus mainEventBus,TaskStore taskStore,
													   PushNotificationSender pushSender,
													   QueueManager queueManager) {
		return new MainEventBusProcessor(mainEventBus, taskStore, pushSender, queueManager);
	}

	@Bean
	@ConditionalOnMissingBean
	public RequestHandler requestHandler(AgentExecutor agentExecutor, TaskStore taskStore, QueueManager queueManager,
	                                     PushNotificationConfigStore pushConfigStore,
	                                     MainEventBusProcessor mainEventBusProcessor,
	                                     @Qualifier("a2aInternal") Executor executor,
										 SpringA2AConfigProvider configProvider,
										 ObjectProvider<TaskAuthorizationProvider> authorizationProvider) {

		// The builder doesn't read the SDK configuration. Without a
		// TaskAuthorizationProvider, the SDK denies all task operations unless
		// a2a.authorization.required is set to false.
		boolean authorizationRequired = Boolean.parseBoolean(configProvider.getValue("a2a.authorization.required"));

		return DefaultRequestHandler.builder()
				.agentExecutor(agentExecutor)
				.taskStore(taskStore)
				.queueManager(queueManager)
				.pushConfigStore(pushConfigStore)
				.mainEventBusProcessor(mainEventBusProcessor)
				.executor(executor)
				.eventConsumerExecutor(executor)
				.authorizationProvider(authorizationProvider.getIfAvailable())
				.authorizationRequired(authorizationRequired)
				.build();
	}

	@Bean
    JSONRPCHandler jsonrpcHandler(
			AgentCard agentCard,
			RequestHandler requestHandler,
			@Qualifier("a2aInternal") Executor executor
	) {
		return new JSONRPCHandler(agentCard, requestHandler, executor);
	}

	@Bean
	CallContextFactory callContextFactory() {
		return new DefaultCallContextFactory();
	}
}
