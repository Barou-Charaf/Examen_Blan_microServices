package ma.cber.customerqueryservice;
import org.springframework.data.jpa.repository.JpaRepository;
public interface CustomerRepository extends JpaRepository<CustomerView, String> {}
