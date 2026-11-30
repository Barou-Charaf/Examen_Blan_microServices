package ma.cber.customercommandservice;

import ma.cber.contracts.customer.*;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.eventsourcing.EventSourcingHandler;
import org.axonframework.modelling.command.AggregateIdentifier;
import org.axonframework.spring.stereotype.Aggregate;
import static org.axonframework.modelling.command.AggregateLifecycle.apply;

@Aggregate
public class CustomerAggregate {
    @AggregateIdentifier private String customerId;
    private CustomerData data;

    protected CustomerAggregate() {}

    @CommandHandler
    public CustomerAggregate(CreateCustomer command) {
        java.util.UUID.fromString(command.customerId());
        java.util.Objects.requireNonNull(command.data(), "Données client obligatoires");
        apply(new CustomerCreated(command.customerId(), command.data()));
    }

    @CommandHandler
    public void handle(UpdateCustomer command) {
        java.util.Objects.requireNonNull(command.data(), "Données client obligatoires");
        apply(new CustomerUpdated(customerId, command.data()));
    }

    @EventSourcingHandler
    public void on(CustomerCreated event) {
        customerId = event.customerId();
        data = event.data();
    }

    @EventSourcingHandler
    public void on(CustomerUpdated event) { data = event.data(); }
}
