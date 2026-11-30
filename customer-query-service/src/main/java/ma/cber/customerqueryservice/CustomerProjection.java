package ma.cber.customerqueryservice;

import ma.cber.contracts.customer.*;
import org.axonframework.eventhandling.*;
import org.axonframework.config.ProcessingGroup;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ProcessingGroup("customer-projection")
public class CustomerProjection {
    private final CustomerRepository repository;
    public CustomerProjection(CustomerRepository repository) { this.repository = repository; }

    @EventHandler
    @Transactional
    public void on(CustomerCreated event, @SequenceNumber long sequence) {
        project(event.customerId(), event.data(), sequence);
    }
    @EventHandler
    @Transactional
    public void on(CustomerUpdated event, @SequenceNumber long sequence) {
        project(event.customerId(), event.data(), sequence);
    }
    private void project(String id, CustomerData data, long sequence) {
        var existing = repository.findById(id);
        if (existing.isEmpty() || existing.get().getLastSequence() < sequence) {
            repository.save(new CustomerView(id, data, sequence));
        }
    }
    @ResetHandler
    @Transactional
    public void reset() { repository.deleteAllInBatch(); }
}
