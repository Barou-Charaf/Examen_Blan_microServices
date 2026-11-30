package ma.cber.customercommandservice;
import ma.cber.contracts.customer.CustomerData;
import org.axonframework.modelling.command.TargetAggregateIdentifier;
public record UpdateCustomer(@TargetAggregateIdentifier String customerId, CustomerData data) {}
