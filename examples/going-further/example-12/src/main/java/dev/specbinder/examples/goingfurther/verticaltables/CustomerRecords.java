package dev.specbinder.examples.goingfurther.verticaltables;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A shop's customer records, kept in memory: each customer is registered once, under an email address, and can later
 * change the postal address through the change of address form.
 */
public class CustomerRecords {

    /** The tier every customer who signs up through the sign-up form starts on. */
    public static final String STARTING_TIER = "bronze";

    /**
     * A postal address.
     *
     * @param street   house number and street
     * @param city     city or town
     * @param postcode postcode
     * @param country  country
     */
    public record Address(String street, String city, String postcode, String country) {
    }

    /**
     * A registered customer.
     *
     * @param firstName   first name
     * @param lastName    last name
     * @param email       email address, which identifies the customer
     * @param phone       phone number, or {@code null} if the customer gave none
     * @param dateOfBirth date of birth, or {@code null} if the customer gave none
     * @param address     postal address, or {@code null} if the customer gave none
     * @param tier        loyalty tier, such as {@code bronze}, {@code silver} or {@code gold}
     * @param newsletter  whether the customer asked for the newsletter
     */
    public record Customer(String firstName, String lastName, String email, String phone, LocalDate dateOfBirth,
                           Address address, String tier, boolean newsletter) {
    }

    /**
     * The change of address form of one customer. Each field is entered on its own, and saving the form replaces the
     * customer's postal address.
     */
    public final class ChangeOfAddressForm {

        private final String email;
        private String street;
        private String city;
        private String postcode;
        private String country;

        private ChangeOfAddressForm(String email) {
            this.email = email;
        }

        /**
         * Enters the house number and street.
         *
         * @param street house number and street
         */
        public void enterStreet(String street) {
            this.street = street;
        }

        /**
         * Enters the city or town.
         *
         * @param city city or town
         */
        public void enterCity(String city) {
            this.city = city;
        }

        /**
         * Enters the postcode.
         *
         * @param postcode postcode
         */
        public void enterPostcode(String postcode) {
            this.postcode = postcode;
        }

        /**
         * Enters the country.
         *
         * @param country country
         */
        public void enterCountry(String country) {
            this.country = country;
        }

        /**
         * Replaces the customer's postal address with the one entered.
         *
         * @throws IllegalStateException if a field of the form is still empty
         */
        public void save() {
            if (street == null || city == null || postcode == null || country == null) {
                throw new IllegalStateException("Fill in the street, city, postcode and country before saving");
            }
            Customer customer = customers.get(email);
            customers.put(email, new Customer(customer.firstName(), customer.lastName(), email, customer.phone(),
                    customer.dateOfBirth(), new Address(street, city, postcode, country), customer.tier(),
                    customer.newsletter()));
        }
    }

    private final Map<String, Customer> customers = new LinkedHashMap<>();

    /** Creates customer records holding no customers yet. */
    public CustomerRecords() {
    }

    /**
     * Registers a customer.
     *
     * @param customer the customer to register
     * @throws IllegalArgumentException if a customer with the same email address is already registered
     */
    public void register(Customer customer) {
        if (customers.containsKey(customer.email())) {
            throw new IllegalArgumentException("A customer with the email " + customer.email()
                    + " is already registered");
        }
        customers.put(customer.email(), customer);
    }

    /**
     * Registers a customer who filled in the sign-up form, which asks only for a name, an email address and a choice
     * about the newsletter. The customer starts on the {@value #STARTING_TIER} tier.
     *
     * @param firstName  first name
     * @param lastName   last name
     * @param email      email address
     * @param newsletter whether the customer asked for the newsletter
     * @throws IllegalArgumentException if a customer with the same email address is already registered
     */
    public void signUp(String firstName, String lastName, String email, boolean newsletter) {
        register(new Customer(firstName, lastName, email, null, null, null, STARTING_TIER, newsletter));
    }

    /**
     * Returns the registered customers.
     *
     * @return the customers, in the order they registered
     */
    public List<Customer> customers() {
        return List.copyOf(customers.values());
    }

    /**
     * Returns the email addresses the newsletter goes to.
     *
     * @return the email addresses of the customers who asked for the newsletter, in the order they registered
     */
    public List<String> newsletterRecipients() {
        return customers.values().stream()
                .filter(Customer::newsletter)
                .map(Customer::email)
                .toList();
    }

    /**
     * Opens the change of address form of a registered customer.
     *
     * @param email email address of the customer
     * @return the form, with every field empty
     * @throws IllegalArgumentException if no customer with the email address is registered
     */
    public ChangeOfAddressForm openChangeOfAddressForm(String email) {
        if (!customers.containsKey(email)) {
            throw new IllegalArgumentException("No customer with the email " + email + " is registered");
        }
        return new ChangeOfAddressForm(email);
    }
}
