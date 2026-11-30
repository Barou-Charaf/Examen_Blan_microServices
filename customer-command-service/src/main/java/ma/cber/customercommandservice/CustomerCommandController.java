package ma.cber.customercommandservice;

import java.net.URI;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import ma.cber.contracts.customer.CustomerData;
import org.axonframework.commandhandling.gateway.CommandGateway;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/customers")
public class CustomerCommandController {
    private final CommandGateway commands;
    public CustomerCommandController(CommandGateway commands) { this.commands = commands; }
    public record Receipt(String id, String status) {}

    @PostMapping
    public CompletableFuture<ResponseEntity<Receipt>> create(@RequestBody CustomerData data) {
        String id = UUID.randomUUID().toString();
        return commands.send(new CreateCustomer(id, data)).thenApply(result ->
            ResponseEntity.created(URI.create("/api/customers/" + id)).body(new Receipt(id, "CREATED")));
    }

    @PutMapping("/{id}")
    public CompletableFuture<ResponseEntity<Receipt>> update(@PathVariable UUID id, @RequestBody CustomerData data) {
        return commands.send(new UpdateCustomer(id.toString(), data)).thenApply(result ->
            ResponseEntity.ok(new Receipt(id.toString(), "UPDATED")));
    }
}
