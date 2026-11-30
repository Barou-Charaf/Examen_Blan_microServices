package ma.cber.customerqueryservice;

import jakarta.persistence.*;
import ma.cber.contracts.customer.CustomerData;

@Entity
@Table(name = "customers")
public class CustomerView {
    @Id @Column(length = 36) private String id;
    @Column(nullable = false) private String name;
    @Column(nullable = false, length = 1000) private String address;
    @Column(nullable = false, length = 254) private String email;
    @Column(nullable = false, length = 40) private String phone;
    private long lastSequence;
    protected CustomerView() {}
    public CustomerView(String id, CustomerData data, long sequence) {
        this.id = id; name = data.name(); address = data.address();
        email = data.email(); phone = data.phone(); lastSequence = sequence;
    }
    public String getId() { return id; }
    public String getName() { return name; }
    public String getAddress() { return address; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public long getLastSequence() { return lastSequence; }
}
