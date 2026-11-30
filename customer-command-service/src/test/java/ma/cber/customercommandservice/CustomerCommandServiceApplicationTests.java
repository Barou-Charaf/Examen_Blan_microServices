package ma.cber.customercommandservice;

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
    "axon.serializer.general=jackson"
})
@org.springframework.context.annotation.Import(CustomerCommandServiceApplicationTests.TestEvents.class)
class CustomerCommandServiceApplicationTests {
    @org.springframework.boot.test.context.TestConfiguration
    static class TestEvents {
        @org.springframework.context.annotation.Bean
        org.axonframework.eventsourcing.eventstore.EventStorageEngine eventStorageEngine() {
            return new org.axonframework.eventsourcing.eventstore.inmemory.InMemoryEventStorageEngine();
        }
    }

    @Test
    void createsUpdatesAndRejectsInvalidRequests() {
        var data = new ma.cber.contracts.customer.CustomerData("Charaf", "Mohammedia", "charaf@example.com", "0600000000");
        var created = client.postForEntity("/api/customers", data, CustomerCommandController.Receipt.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String id = created.getBody().id();
        var updated = client.exchange("/api/customers/" + id, org.springframework.http.HttpMethod.PUT,
            new org.springframework.http.HttpEntity<>(data), String.class);
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        var bad = client.postForEntity("/api/customers", java.util.Map.of("name", "", "email", "invalid"), String.class);
        assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var missing = client.exchange("/api/customers/" + java.util.UUID.randomUUID(), org.springframework.http.HttpMethod.PUT,
            new org.springframework.http.HttpEntity<>(data), String.class);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Autowired private TestRestTemplate client;

    @Test
    void exposesHealthyHttpEndpoint() {
        var response = client.getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }
}
