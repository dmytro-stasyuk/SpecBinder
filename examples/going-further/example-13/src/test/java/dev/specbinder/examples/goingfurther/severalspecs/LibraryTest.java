package dev.specbinder.examples.goingfurther.severalspecs;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Concrete test class implementing the steps of all three specs in Library.specb against an in-memory
 * {@link Library}.
 * <p>
 * The specs share this one class: a step written in two specs, like {@code "Sam" is a member of the library} or
 * {@code "Pride and Prejudice" should be on the shelf}, is one step method, implemented once. Each spec's scenarios
 * run in a {@code @Nested} class of the generated LibraryScenarios, with a fresh instance of this class — and so a
 * fresh {@link Library} — for each scenario.
 */
public class LibraryTest extends LibraryScenarios {

    private final Library library = new Library();
    private boolean lastLoanLent;

    @Override
    public void $p1IsAMemberOfTheLibrary(String member) {
        library.join(member);
    }

    @Override
    public void theLibraryHasACopyOf$p1(String title) {
        library.addCopy(title);
    }

    @Override
    public void $p1Borrows$p2(String member, String title) {
        lastLoanLent = library.lend(title, member);
    }

    @Override
    public void $p1ShouldBeOnLoanTo$p2(String title, String member) {
        assertTrue(library.loansOf(member).contains(title), title + " on loan to " + member);
    }

    /**
     * Lends the member as many other books as the step says, so the next loan is the one the scenario is about.
     */
    @Override
    public void $p1AlreadyHas$p2BooksOnLoan(String member, Integer numberOfBooks) {
        for (int i = 1; i <= numberOfBooks; i++) {
            String title = "Other book " + i;
            library.addCopy(title);
            library.lend(title, member);
        }
    }

    @Override
    public void theLoanShouldBeRefused() {
        assertFalse(lastLoanLent, "The loan should have been refused");
    }

    @Override
    public void $p1ShouldBeOnTheShelf(String title) {
        assertTrue(library.isOnShelf(title), title + " on the shelf");
    }

    @Override
    public void $p1HasBorrowed$p2(String member, String title) {
        library.addCopy(title);
        library.lend(title, member);
    }

    @Override
    public void $p1Returns$p2After$p3Days(String member, String title, Integer daysOnLoan) {
        library.takeBack(title, member, daysOnLoan);
    }

    /**
     * Compares the amounts to two decimal places, so {@code "0.00"} in the spec matches no fines at all.
     */
    @Override
    public void $p1ShouldOwe$p2InFines(String member, BigDecimal fines) {
        assertEquals(fines.setScale(2), library.finesOwedBy(member).setScale(2), "Fines owed by " + member);
    }
}
