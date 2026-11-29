package dev.specbinder.examples.goingfurther.verticaltables;

import dev.specbinder.examples.goingfurther.verticaltables.CustomerRecords.Address;
import dev.specbinder.examples.goingfurther.verticaltables.CustomerRecords.ChangeOfAddressForm;
import dev.specbinder.examples.goingfurther.verticaltables.CustomerRecords.Customer;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Concrete test class implementing the CustomerRecords steps against in-memory {@link CustomerRecords}.
 * <p>
 * Nothing here knows which tables are written vertically. The steps taking {@code List<CustomersParam>} get the same
 * records whether the spec writes the table vertically, as the Background and the When step do, or normally, as the
 * Then steps do. Those steps share {@code CustomersParam} because their text ends with the same word, so a column a
 * table leaves out is {@code null} in that table's records.
 */
public class CustomerRecordsTest extends CustomerRecordsScenarios {

    private final CustomerRecords records = new CustomerRecords();
    private ChangeOfAddressForm changeOfAddressForm;

    @Override
    public void theShopHasTheseCustomers(List<CustomersParam> customers) {
        customers.forEach(customer -> records.register(toCustomer(customer)));
    }

    @Override
    public void theShopRegistersTheseCustomers(List<CustomersParam> customers) {
        customers.forEach(customer -> records.register(toCustomer(customer)));
    }

    /**
     * Checks the registered customers in the order they registered, comparing only the columns the table has.
     */
    @Override
    public void theShopShouldHaveTheseCustomers(List<CustomersParam> expectedCustomers) {
        List<Customer> customers = records.customers();
        assertEquals(expectedCustomers.size(), customers.size(), "Number of registered customers");
        for (int i = 0; i < customers.size(); i++) {
            CustomersParam expected = expectedCustomers.get(i);
            Customer actual = customers.get(i);
            assertAll("Customer " + (i + 1),
                    () -> assertIfGiven(expected.firstName(), actual.firstName()),
                    () -> assertIfGiven(expected.lastName(), actual.lastName()),
                    () -> assertIfGiven(expected.email(), actual.email()),
                    () -> assertIfGiven(expected.phone(), actual.phone()),
                    () -> assertIfGiven(expected.dateOfBirth(), String.valueOf(actual.dateOfBirth())),
                    () -> assertIfGiven(expected.street(), addressField(actual, Address::street)),
                    () -> assertIfGiven(expected.city(), addressField(actual, Address::city)),
                    () -> assertIfGiven(expected.postcode(), addressField(actual, Address::postcode)),
                    () -> assertIfGiven(expected.country(), addressField(actual, Address::country)),
                    () -> assertIfGiven(expected.tier(), actual.tier()),
                    () -> assertIfGiven(expected.newsletter(), actual.newsletter()));
        }
    }

    @Override
    public void aCustomerFillsInTheSignUpForm(List<FormParam> form) {
        form.forEach(entry -> records.signUp(entry.firstName(), entry.lastName(), entry.email(), entry.newsletter()));
    }

    @Override
    public void theNewsletterShouldGoTo$p1(String recipients) {
        assertEquals(recipients, String.join(", ", records.newsletterRecipients()));
    }

    @Override
    public void openTheChangeOfAddressFormFor$p1(String email) {
        changeOfAddressForm = records.openChangeOfAddressForm(email);
    }

    @Override
    public void enter$p1AsTheStreet(String street) {
        changeOfAddressForm.enterStreet(street);
    }

    @Override
    public void enter$p1AsTheCity(String city) {
        changeOfAddressForm.enterCity(city);
    }

    @Override
    public void enter$p1AsThePostcode(String postcode) {
        changeOfAddressForm.enterPostcode(postcode);
    }

    @Override
    public void enter$p1AsTheCountry(String country) {
        changeOfAddressForm.enterCountry(country);
    }

    @Override
    public void saveTheChangeOfAddress() {
        changeOfAddressForm.save();
    }

    private static Customer toCustomer(CustomersParam customer) {
        return new Customer(
                customer.firstName(),
                customer.lastName(),
                customer.email(),
                customer.phone(),
                LocalDate.parse(customer.dateOfBirth()),
                new Address(customer.street(), customer.city(), customer.postcode(), customer.country()),
                customer.tier(),
                customer.newsletter());
    }

    private static String addressField(Customer customer, Function<Address, String> field) {
        return customer.address() == null ? null : field.apply(customer.address());
    }

    /** A column the table leaves out is {@code null}, and isn't checked. */
    private static void assertIfGiven(Object expected, Object actual) {
        if (expected != null) {
            assertEquals(expected, actual);
        }
    }
}
