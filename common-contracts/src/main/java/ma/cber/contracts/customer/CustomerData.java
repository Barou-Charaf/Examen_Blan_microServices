package ma.cber.contracts.customer;

/** Données validées et sérialisables partagées par les événements Customer. */
public record CustomerData(String name, String address, String email, String phone) {
    public CustomerData {
        name = required(name, "name", 255);
        address = required(address, "address", 1000);
        email = required(email, "email", 254);
        phone = required(phone, "phone", 40);
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("Adresse email invalide");
        }
    }
    private static String required(String value, String field, int maximum) {
        if (value == null || value.isBlank() || value.strip().length() > maximum) {
            throw new IllegalArgumentException(field + " obligatoire, maximum " + maximum + " caractères");
        }
        return value.strip();
    }
}
