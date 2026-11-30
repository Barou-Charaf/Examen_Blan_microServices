package ma.cber.customercommandservice;

import org.axonframework.commandhandling.CommandBus;
import org.axonframework.commandhandling.CommandExecutionException;
import org.axonframework.modelling.command.AggregateNotFoundException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CommandFailureConfiguration {
    @Bean
    SmartInitializingSingleton customerCommandFailures(CommandBus commandBus) {
        return () -> commandBus.registerHandlerInterceptor((unit, chain) -> {
            try { return chain.proceed(); }
            catch (AggregateNotFoundException missing) {
                // Le code métier reste disponible après le passage par Axon Server.
                throw new CommandExecutionException("Client introuvable", missing, "CUSTOMER_NOT_FOUND");
            }
        });
    }
}
