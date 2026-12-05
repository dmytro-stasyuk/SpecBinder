package dev.specbinder.examples.goingfurther.severalspecs;

import java.math.BigDecimal;
import java.util.*;

/**
 * A small library, kept in memory: members borrow copies of books from the shelf, up to {@value #MAX_LOANS} at a
 * time, and pay a fine for each day they keep a book past the loan period.
 */
public class Library {

    /** The number of books a member can have on loan at a time. */
    public static final int MAX_LOANS = 3;

    /** The number of days a member can keep a book without a fine. */
    public static final int LOAN_DAYS = 21;

    /** The fine for each day a book is kept past {@value #LOAN_DAYS} days. */
    public static final BigDecimal FINE_PER_DAY = new BigDecimal("0.20");

    private final Set<String> members = new HashSet<>();
    private final Map<String, Integer> copiesOnShelf = new HashMap<>();
    private final Map<String, List<String>> loans = new HashMap<>();
    private final Map<String, BigDecimal> fines = new HashMap<>();

    /** Opens an empty library, with no members and no books on the shelf. */
    public Library() {
    }

    /**
     * Makes someone a member of the library.
     *
     * @param member the member's name
     */
    public void join(String member) {
        members.add(member);
        loans.put(member, new ArrayList<>());
        fines.put(member, BigDecimal.ZERO);
    }

    /**
     * Puts one more copy of a book on the shelf.
     *
     * @param title the book's title
     */
    public void addCopy(String title) {
        copiesOnShelf.merge(title, 1, Integer::sum);
    }

    /**
     * Lends a copy of a book from the shelf to a member, unless the member already has {@value #MAX_LOANS} books on
     * loan.
     *
     * @param title  the book's title
     * @param member the member's name
     * @return {@code true} if the book was lent, {@code false} if the loan was refused
     * @throws IllegalArgumentException if the person is not a member, or no copy of the book is on the shelf
     */
    public boolean lend(String title, String member) {
        List<String> memberLoans = loansOf(member);
        if (copiesOnShelf.getOrDefault(title, 0) == 0) {
            throw new IllegalArgumentException("No copy of " + title + " is on the shelf");
        }
        if (memberLoans.size() >= MAX_LOANS) {
            return false;
        }
        copiesOnShelf.merge(title, -1, Integer::sum);
        memberLoans.add(title);
        return true;
    }

    /**
     * Takes back a book a member has on loan, puts it back on the shelf, and adds a fine for each day past
     * {@value #LOAN_DAYS} days.
     *
     * @param title      the book's title
     * @param member     the member's name
     * @param daysOnLoan the number of days since the member borrowed the book
     * @throws IllegalArgumentException if the member does not have the book on loan
     */
    public void takeBack(String title, String member, int daysOnLoan) {
        if (!loansOf(member).remove(title)) {
            throw new IllegalArgumentException(member + " does not have " + title + " on loan");
        }
        copiesOnShelf.merge(title, 1, Integer::sum);
        int daysLate = Math.max(0, daysOnLoan - LOAN_DAYS);
        fines.merge(member, FINE_PER_DAY.multiply(BigDecimal.valueOf(daysLate)), BigDecimal::add);
    }

    /**
     * Tells whether a book can be borrowed now.
     *
     * @param title the book's title
     * @return whether at least one copy of the book is on the shelf
     */
    public boolean isOnShelf(String title) {
        return copiesOnShelf.getOrDefault(title, 0) > 0;
    }

    /**
     * Lists the books a member has on loan.
     *
     * @param member the member's name
     * @return the titles the member has on loan, in the order borrowed
     * @throws IllegalArgumentException if the person is not a member
     */
    public List<String> loansOf(String member) {
        if (!members.contains(member)) {
            throw new IllegalArgumentException(member + " is not a member of the library");
        }
        return loans.get(member);
    }

    /**
     * Tells how much a member owes in fines for books returned late.
     *
     * @param member the member's name
     * @return the fines the member owes
     */
    public BigDecimal finesOwedBy(String member) {
        return fines.get(member);
    }
}
