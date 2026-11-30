package ma.cber.customerqueryservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.assertThat;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.cloud.config.enabled=false", "eureka.client.enabled=false",
    "spring.cloud.discovery.enabled=false", "axon.axonserver.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:customer;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop", "axon.serializer.general=jackson"
})
class CustomerQueryServiceApplicationTests {
    @Autowired private org.axonframework.config.Configuration axon;
    @Autowired private CustomerProjection projection;

    @Test
    void projectionFailureIsPropagatedInsteadOfAcknowledged() {
        var failure = new java.sql.SQLException("database unavailable");
        var handler = axon.eventProcessingConfiguration().listenerInvocationErrorHandler("customer-projection");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.onError(failure,
            new org.axonframework.eventhandling.GenericEventMessage<>("test"), null))
            .isSameAs(failure);
    }

    @Autowired private CustomerRepository repository;

    @Test
    void projectsEventsIdempotentlyAndServesPagedReads() {
        String id = java.util.UUID.randomUUID().toString();
        var first = new ma.cber.contracts.customer.CustomerData("Charaf", "Mohammedia", "charaf@example.com", "0600000000");
        var next = new ma.cber.contracts.customer.CustomerData("Charaf Barou", "Casablanca", "charaf@example.com", "0600000000");
        projection.on(new ma.cber.contracts.customer.CustomerCreated(id, first), 0);
        projection.on(new ma.cber.contracts.customer.CustomerUpdated(id, next), 1);
        projection.on(new ma.cber.contracts.customer.CustomerCreated(id, first), 0);
        projection.on(new ma.cber.contracts.customer.CustomerUpdated(id, next), 1);
        assertThat(repository.findById(id).orElseThrow().getName()).isEqualTo("Charaf Barou");
        var response = client.getForEntity("/api/customers/" + id, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("Charaf Barou").doesNotContain("lastSequence");
        assertThat(client.getForEntity("/api/customers?page=0&size=10", String.class).getBody()).contains("totalElements", id);
        assertThat(client.getForEntity("/api/customers?size=101", String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(client.getForEntity("/api/customers/" + java.util.UUID.randomUUID(), String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        projection.reset();
        assertThat(repository.count()).isZero();
        projection.on(new ma.cber.contracts.customer.CustomerCreated(id, first), 0);
        projection.on(new ma.cber.contracts.customer.CustomerUpdated(id, next), 1);
        assertThat(repository.findById(id).orElseThrow().getName()).isEqualTo("Charaf Barou");
    }

    @Autowired private TestRestTemplate client;

    @Test
    void exposesHealthyHttpEndpoint() {
        var response = client.getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }
}
