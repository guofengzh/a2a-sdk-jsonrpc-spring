package llms.devs.a2a.chatclient;

import llms.devs.a2a.server.jsonrpc.controller.MessageController;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Configuration
public class ControllerCheckConfig {

    @Bean
    public ApplicationRunner checkController(
            ApplicationContext context,
            RequestMappingHandlerMapping handlerMapping) {
        return args -> {
            // 1. Check if the bean exists in the context
            boolean beanExists = context.getBean(MessageController.class) != null;
            System.out.println("Bean registered: " + beanExists);

            // 2. Check all mapped URLs and their controller methods
            handlerMapping.getHandlerMethods().forEach((info, method) -> {
                //if (method.getBeanType().getSimpleName().equals("YourController")) {
                    System.out.println("Mapped route: " + info + " -> " + method);
                //}
            });
        };
    }
}
