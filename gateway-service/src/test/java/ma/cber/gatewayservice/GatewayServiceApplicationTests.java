package ma.cber.gatewayservice;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.cloud.config.enabled=false",
    "eureka.client.enabled=false",
    "spring.config.import=optional:file:../config-repo/gateway-service.yml",
    "spring.cloud.loadbalancer.cache.enabled=false"
})
class GatewayServiceApplicationTests {
    private static final Map<String, HttpServer> BACKENDS = new LinkedHashMap<>();
    @Autowired private WebTestClient client;

    @DynamicPropertySource
    static void discovery(DynamicPropertyRegistry properties) throws IOException {
        for (String name : new String[]{"customer-query-service", "customer-command-service",
                "inventory-query-service", "inventory-command-service", "order-query-service",
                "order-command-service", "analytics-service"}) {
            var backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            backend.createContext("/", exchange -> {
                var request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                var body = (name + "|" + exchange.getRequestMethod() + "|" + exchange.getRequestURI()
                    + "|" + request).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("X-Backend", name);
                exchange.getResponseHeaders().add("Content-Type", "text/plain");
                if (exchange.getRequestMethod().equals("HEAD")) {
                    exchange.sendResponseHeaders(200, -1);
                } else {
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            backend.start();
            BACKENDS.put(name, backend);
            properties.add("spring.cloud.discovery.client.simple.instances." + name + "[0].uri",
                () -> "http://127.0.0.1:" + backend.getAddress().getPort());
        }
    }

    @AfterAll
    static void stopBackends() { BACKENDS.values().forEach(server -> server.stop(0)); }

    @ParameterizedTest
    @CsvSource({
        "GET,/api/customers,customer-query-service", "HEAD,/api/customers/42,customer-query-service",
        "POST,/api/customers,customer-command-service", "PATCH,/api/customers/42,customer-command-service",
        "GET,/api/products,inventory-query-service", "POST,/api/products,inventory-command-service",
        "GET,/api/categories,inventory-query-service", "PUT,/api/categories/42,inventory-command-service",
        "GET,/api/orders/42,order-query-service", "POST,/api/orders/42/activate,order-command-service",
        "DELETE,/api/orders/42/lines/1,order-command-service", "GET,/api/analytics,analytics-service"
    })
    void routesByPathAndHttpMethod(String method, String path, String backend) {
        client.method(HttpMethod.valueOf(method)).uri(path).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("X-Backend", backend);
    }

    @Test
    void preservesBodyPathAndQueryString() {
        client.post().uri("/api/orders/42/activate?source=test").bodyValue("payload")
            .exchange().expectStatus().isOk().expectBody(String.class)
            .isEqualTo("order-command-service|POST|/api/orders/42/activate?source=test|payload");
    }

    @Test
    void doesNotExposeTechnicalServicesOrAutomaticDiscoveryRoutes() {
        for (String path : new String[]{"/eureka/apps", "/customer-query-service/actuator/health",
                "/api/customers-extra", "/actuator/env"}) {
            client.get().uri(path).exchange().expectStatus().isNotFound();
        }
        client.post().uri("/api/analytics").exchange().expectStatus().isNotFound();
    }

    @Test
    void exposesHealthyHttpEndpoint() {
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }
}
