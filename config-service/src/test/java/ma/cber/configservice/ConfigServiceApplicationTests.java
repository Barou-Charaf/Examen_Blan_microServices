package ma.cber.configservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.databind.JsonNode;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.cloud.config.server.native.search-locations=file:../config-repo/"
})
class ConfigServiceApplicationTests {
    @Autowired private TestRestTemplate client;

    @Test
    void servesSharedAndApplicationConfiguration() {
        var response = client.getForEntity("/customer-query-service/default", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var properties = response.getBody().path("propertySources").toString();
        assertThat(properties).contains("local-config-repo", "platform.responsibility", "query");
    }

    @Test
    void servesGatewayRoutesFromTheSameRepository() {
        var response = client.getForEntity("/gateway-service/default", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("propertySources").toString())
            .contains("lb://customer-query-service", "lb://order-command-service", "analytics-query");
    }

    @Test
    void exposesHealthyHttpEndpoint() {
        assertThat(client.getForEntity("/actuator/health", String.class).getStatusCode())
            .isEqualTo(HttpStatus.OK);
    }
}
