package llms.devs.a2a.server.config;

import java.util.Map;
import java.util.concurrent.Executor;

import jakarta.enterprise.inject.Instance;
import llms.devs.a2a.server.context.CallContextFactory;
import llms.devs.a2a.server.context.DefaultCallContextFactory;
import llms.devs.a2a.server.instance.SpringCdiInstanceBridge;
import org.a2aproject.sdk.server.ExtendedAgentCard;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.a2aproject.sdk.server.config.DefaultValuesConfigProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.events.QueueManager;
import org.a2aproject.sdk.server.multitenancy.AgentCardRouter;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.server.tasks.*;
import org.a2aproject.sdk.spec.*;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.jspecify.annotations.Nullable;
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
	@ConditionalOnMissingBean
	public TaskStore taskStore() {
		return new InMemoryTaskStore();
	}

	@Bean
	@ConditionalOnMissingBean
	public MainEventBus mainEventBus() {
		return new MainEventBus();
	}

	@Bean
	@ConditionalOnMissingBean
	QueueManager queueManager(TaskStore taskStore, MainEventBus mainEventBus) {
		return new InMemoryQueueManager((TaskStateProvider) taskStore, mainEventBus);
	}

	@Bean
	@ConditionalOnMissingBean
	public PushNotificationConfigStore pushNotificationConfigStore() {
		return new InMemoryPushNotificationConfigStore();
	}

	@Bean
	@ConditionalOnMissingBean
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
	@ConditionalOnMissingBean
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

	/**
	 * if you only have a single tenant, you don't even need AgentCardRouter unless you actually want tenant-based routing!
	 */
	@Bean
	@ConditionalOnMissingBean
	AgentCardRouter agentCardRouter(Map<String, AgentCard> agentCards) {
		final AgentCard publicAgentCard = agentCards.getOrDefault("publicAgentCard", agentCards.get("agentCard"));
		final AgentCard extendedCard = agentCards.get("extendedAgentCard");
		return new AgentCardRouter() {
			@Override
			public @Nullable AgentCard resolveExtendedCard(@Nullable String tenant) {
				return extendedCard;
			}

			@Override
			public @Nullable AgentCard resolvePublicCard(@Nullable String tenant) {
				return publicAgentCard;
			}
		};
	}

	@Bean
	@ConditionalOnMissingBean
	JSONRPCHandler jsonrpcHandler(
			Map<String, AgentCard> agentCards,
			RequestHandler requestHandler,
			@Qualifier("a2aInternal") Executor executor,
			ObjectProvider<AgentCardRouter> agentCardRouterProvider
	) {
		AgentCard publicCard = agentCards.getOrDefault("publicAgentCard", agentCards.get("agentCard"));
		AgentCard extendedCard = agentCards.get("extendedAgentCard");

		Instance<AgentCard> agentCardInstance = SpringCdiInstanceBridge.ofSingle(publicCard);
		Instance<AgentCard> extendedAgentCardInstance = SpringCdiInstanceBridge.ofSingle(extendedCard);
		Instance<AgentCardRouter> agentCardRouterInstance = new SpringCdiInstanceBridge<>(agentCardRouterProvider);

		return new JSONRPCHandler(
				agentCardInstance,
				extendedAgentCardInstance,
				requestHandler,
				executor,
				agentCardRouterInstance
		);
	}

	@Bean
	CallContextFactory callContextFactory() {
		return new DefaultCallContextFactory();
	}
}
