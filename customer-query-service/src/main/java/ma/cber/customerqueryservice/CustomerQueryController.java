package ma.cber.customerqueryservice;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/customers")
public class CustomerQueryController {
    private final CustomerRepository repository;
    public CustomerQueryController(CustomerRepository repository) { this.repository = repository; }
    public record CustomerResponse(String id, String name, String address, String email, String phone) {
        static CustomerResponse from(CustomerView view) {
            return new CustomerResponse(view.getId(), view.getName(), view.getAddress(), view.getEmail(), view.getPhone());
        }
    }
    public record CustomerPage(List<CustomerResponse> content, int page, int size, long totalElements, int totalPages) {}
    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable UUID id) {
        return repository.findById(id.toString()).map(CustomerResponse::from)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Client introuvable"));
    }
    @GetMapping
    public CustomerPage list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page >= 0 et taille entre 1 et 100");
        }
        var result = repository.findAll(PageRequest.of(page, size, Sort.by("id")));
        return new CustomerPage(result.getContent().stream().map(CustomerResponse::from).toList(),
            page, size, result.getTotalElements(), result.getTotalPages());
    }
}
