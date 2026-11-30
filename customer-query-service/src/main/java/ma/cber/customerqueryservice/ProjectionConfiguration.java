package ma.cber.customerqueryservice;

import org.axonframework.config.ConfigurerModule;
import org.axonframework.eventhandling.PropagatingErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ProjectionConfiguration {
    @Bean
    ConfigurerModule projectionFailurePolicy() {
        // Une erreur SQL doit annuler le traitement et empêcher l'avancement du token.
        return configurer -> configurer.eventProcessing()
            .registerListenerInvocationErrorHandler("customer-projection",
                configuration -> PropagatingErrorHandler.instance());
    }
}
