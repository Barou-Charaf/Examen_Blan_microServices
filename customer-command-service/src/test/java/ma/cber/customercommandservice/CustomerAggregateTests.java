package ma.cber.customercommandservice;

import ma.cber.contracts.customer.*;
import org.axonframework.test.aggregate.AggregateTestFixture;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CustomerAggregateTests {
    private final String id = "2b9a508e-e65b-4149-9edb-afd61be8e8c1";
    private final CustomerData data = new CustomerData("Charaf", "Mohammedia", "charaf@example.com", "0600000000");
    @Test void creationEmitsAnEvent() {
        new AggregateTestFixture<>(CustomerAggregate.class).givenNoPriorActivity()
            .when(new CreateCustomer(id, data)).expectSuccessfulHandlerExecution()
            .expectEvents(new CustomerCreated(id, data));
    }
    @Test void updateReconstructsTheAggregateFromHistory() {
        var update = new CustomerData("Charaf Barou", "Casablanca", "charaf@example.com", "0600000000");
        new AggregateTestFixture<>(CustomerAggregate.class).given(new CustomerCreated(id, data))
            .when(new UpdateCustomer(id, update)).expectSuccessfulHandlerExecution()
            .expectEvents(new CustomerUpdated(id, update));
    }
    @Test void invalidDataCannotProduceACommand() {
        assertThatThrownBy(() -> new CustomerData(" ", "Address", "a@b.com", "06")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CustomerData("Name", "Address", "bad", "06")).isInstanceOf(IllegalArgumentException.class);
    }
}
