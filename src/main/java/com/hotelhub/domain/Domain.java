package com.hotelhub.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Domain model. Business rules are expressed through value objects and polymorphic states. */
public final class Domain {
    private Domain() {}
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public record Money(BigDecimal amount) {
        public Money {
            Objects.requireNonNull(amount, "amount");
            amount = amount.setScale(2, ROUNDING);
        }
        public static Money of(String value) { return new Money(new BigDecimal(value)); }
        public static Money of(BigDecimal value) { return new Money(value); }
        public Money add(Money other) { return new Money(amount.add(other.amount)); }
        @Override public String toString() { return amount.toPlainString(); }
    }

    public record Email(String value) {
        public Email {
            if (value == null || !value.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"))
                throw new InvalidEmailException("Invalid email address: " + value);
            value = value.trim();
        }
        @Override public String toString() { return value; }
    }

    public record DateRange(LocalDate checkIn, LocalDate checkOut) {
        public DateRange {
            Objects.requireNonNull(checkIn, "check-in");
            Objects.requireNonNull(checkOut, "check-out");
            if (!checkOut.isAfter(checkIn)) throw new InvalidDateRangeException("Check-out must be after check-in");
        }
        public long nights() { return ChronoUnit.DAYS.between(checkIn, checkOut); }
        public boolean overlaps(DateRange other) {
            return checkIn.isBefore(other.checkOut) && other.checkIn.isBefore(checkOut);
        }
        public long nightsWithin(DateRange period) {
            LocalDate start = checkIn.isAfter(period.checkIn) ? checkIn : period.checkIn;
            LocalDate end = checkOut.isBefore(period.checkOut) ? checkOut : period.checkOut;
            return end.isAfter(start) ? ChronoUnit.DAYS.between(start, end) : 0;
        }
    }

    public enum Membership {
        REGULAR("1.00"), SILVER("0.95"), GOLD("0.90");
        private final BigDecimal discount;
        Membership(String discount) { this.discount = new BigDecimal(discount); }
        public BigDecimal discountFactor() { return discount; }
        public boolean hasGuaranteedFullRefund() { return this == GOLD; }
    }

    public enum RoomStatus { AVAILABLE, OCCUPIED, DIRTY, MAINTENANCE }

    public abstract static class Room {
        private final int number;
        private RoomStatus status;
        protected Room(int number, RoomStatus status) {
            if (number <= 0) throw new IllegalArgumentException("Room number must be positive");
            this.number = number;
            this.status = Objects.requireNonNull(status);
        }
        public final int number() { return number; }
        public final RoomStatus status() { return status; }
        public final void markOccupied() { status = RoomStatus.OCCUPIED; }
        public final void markDirty() { status = RoomStatus.DIRTY; }
        public final void markAvailable() { status = RoomStatus.AVAILABLE; }
        public final boolean isUnderMaintenance() { return status == RoomStatus.MAINTENANCE; }
        public final boolean canCheckIn() { return status == RoomStatus.AVAILABLE; }
        public abstract String typeName();
        public abstract BigDecimal nightlyCharge();
        public BigDecimal oneTimeCharge() { return BigDecimal.ZERO; }
        @Override public String toString() { return number + " " + typeName() + " [" + status + "]"; }
    }

    public static final class SingleRoom extends Room {
        public SingleRoom(int number, RoomStatus status) { super(number, status); }
        public String typeName() { return "SINGLE"; }
        public BigDecimal nightlyCharge() { return new BigDecimal("50.00"); }
    }
    public static final class DoubleRoom extends Room {
        public DoubleRoom(int number, RoomStatus status) { super(number, status); }
        public String typeName() { return "DOUBLE"; }
        // 80 room charge + 10 breakfast for two, both per night.
        public BigDecimal nightlyCharge() { return new BigDecimal("90.00"); }
    }
    public static final class SuiteRoom extends Room {
        public SuiteRoom(int number, RoomStatus status) { super(number, status); }
        public String typeName() { return "SUITE"; }
        // 150 suite + 30 butler per night; welcome basket is one-time.
        public BigDecimal nightlyCharge() { return new BigDecimal("180.00"); }
        public BigDecimal oneTimeCharge() { return new BigDecimal("25.00"); }
    }

    public record Guest(String name, Email email, Optional<String> phone, Membership membership) {
        public Guest {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("Guest name is required");
            Objects.requireNonNull(email, "email");
            phone = phone == null ? Optional.empty() : phone.map(String::trim).filter(s -> !s.isEmpty());
            Objects.requireNonNull(membership, "membership");
        }
    }

    public enum BookingStatus { PENDING, CONFIRMED, CHECKED_IN, CHECKED_OUT, CANCELLED, NO_SHOW }
    public enum BookingAction { PAY, CHECK_IN, CHECK_OUT, CANCEL, NO_SHOW, UNDO_CHECK_IN, UNDO_CHECK_OUT, UNDO_CANCEL, REMOVE_PENDING }

    public interface BookingState {
        BookingStatus status();
        BookingStatus next(BookingAction action, BookingStatus previousStatus);
        default boolean allows(BookingAction action) {
            try { next(action, status()); return true; }
            catch (InvalidStateTransitionException ex) { return false; }
        }
        default boolean reservesRoom() { return false; }
        default boolean cancellationIsUnpaid() { return false; }
        default boolean includedInRevenue() { return false; }
        default boolean includedInOccupancy() { return false; }
    }
    public static final class PendingState implements BookingState {
        private static final Map<BookingAction, BookingStatus> NEXT = Map.of(
                BookingAction.PAY, BookingStatus.CONFIRMED,
                BookingAction.CANCEL, BookingStatus.CANCELLED,
                BookingAction.REMOVE_PENDING, BookingStatus.PENDING);
        public BookingStatus status() { return BookingStatus.PENDING; }
        public BookingStatus next(BookingAction action, BookingStatus previous) {
            BookingStatus next = NEXT.get(action);
            if (next == null) throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is PENDING");
            return next;
        }
        public boolean reservesRoom() { return true; }
        public boolean cancellationIsUnpaid() { return true; }
    }
    public static final class ConfirmedState implements BookingState {
        private static final Map<BookingAction, BookingStatus> NEXT = Map.of(
                BookingAction.CHECK_IN, BookingStatus.CHECKED_IN,
                BookingAction.CANCEL, BookingStatus.CANCELLED,
                BookingAction.NO_SHOW, BookingStatus.NO_SHOW);
        public BookingStatus status() { return BookingStatus.CONFIRMED; }
        public BookingStatus next(BookingAction action, BookingStatus previous) {
            BookingStatus next = NEXT.get(action);
            if (next == null) throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is CONFIRMED");
            return next;
        }
        public boolean reservesRoom() { return true; }
        public boolean includedInRevenue() { return true; }
        public boolean includedInOccupancy() { return true; }
    }
    public static final class CheckedInState implements BookingState {
        private static final Map<BookingAction, BookingStatus> NEXT = Map.of(
                BookingAction.CHECK_OUT, BookingStatus.CHECKED_OUT,
                BookingAction.UNDO_CHECK_IN, BookingStatus.CONFIRMED);
        public BookingStatus status() { return BookingStatus.CHECKED_IN; }
        public BookingStatus next(BookingAction action, BookingStatus previous) {
            BookingStatus next = NEXT.get(action);
            if (next == null) throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is CHECKED_IN");
            return next;
        }
        public boolean reservesRoom() { return true; }
        public boolean includedInRevenue() { return true; }
        public boolean includedInOccupancy() { return true; }
    }
    public static final class CheckedOutState implements BookingState {
        public BookingStatus status() { return BookingStatus.CHECKED_OUT; }
        public BookingStatus next(BookingAction action, BookingStatus previous) {
            if (action == BookingAction.UNDO_CHECK_OUT) return BookingStatus.CHECKED_IN;
            throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is CHECKED_OUT");
        }
        public boolean includedInRevenue() { return true; }
        public boolean includedInOccupancy() { return true; }
    }
    public static final class CancelledState implements BookingState {
        private final BookingStatus previousStatus;
        public CancelledState(BookingStatus previousStatus) { this.previousStatus = Objects.requireNonNull(previousStatus); }
        public BookingStatus status() { return BookingStatus.CANCELLED; }
        public BookingStatus next(BookingAction action, BookingStatus previous) {
            if (action == BookingAction.UNDO_CANCEL) return previousStatus;
            throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is CANCELLED");
        }
    }
    public static final class NoShowState implements BookingState {
        public BookingStatus status() { return BookingStatus.NO_SHOW; }
        public BookingStatus next(BookingAction action, BookingStatus previous) {
            throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is NO_SHOW");
        }
    }

    private static final Map<BookingStatus, java.util.function.Function<BookingStatus, BookingState>> STATE_FACTORIES = Map.of(
            BookingStatus.PENDING, ignored -> new PendingState(),
            BookingStatus.CONFIRMED, ignored -> new ConfirmedState(),
            BookingStatus.CHECKED_IN, ignored -> new CheckedInState(),
            BookingStatus.CHECKED_OUT, ignored -> new CheckedOutState(),
            BookingStatus.CANCELLED, CancelledState::new,
            BookingStatus.NO_SHOW, ignored -> new NoShowState());

    private static BookingState stateFor(BookingStatus status, BookingStatus previousStatus) {
        java.util.function.Function<BookingStatus, BookingState> factory = STATE_FACTORIES.get(Objects.requireNonNull(status));
        if (factory == null) throw new IllegalArgumentException("Unknown booking state " + status);
        return factory.apply(previousStatus);
    }

    public static final class Booking {
        private final long id;
        private final Guest guest;
        private final Room room;
        private final DateRange dates;
        private final Money total;
        private final String pricingPolicy;
        private final Set<String> extras;
        private final String specialRequests;
        private BookingState state = new PendingState();
        private com.hotelhub.payment.Payments.PaymentGateway originalProvider;
        private String transactionReference;
        private Money refund = Money.of("0.00");

        public Booking(long id, Guest guest, Room room, DateRange dates, Money total,
                       String pricingPolicy, Set<String> extras, String specialRequests) {
            this.id = id; this.guest = Objects.requireNonNull(guest); this.room = Objects.requireNonNull(room);
            this.dates = Objects.requireNonNull(dates); this.total = Objects.requireNonNull(total);
            this.pricingPolicy = Objects.requireNonNull(pricingPolicy);
            this.extras = Collections.unmodifiableSet(new LinkedHashSet<>(extras));
            this.specialRequests = specialRequests == null ? "" : specialRequests;
        }
        public long id() { return id; }
        public Guest guest() { return guest; }
        public Room room() { return room; }
        public DateRange dates() { return dates; }
        public Money total() { return total; }
        public String pricingPolicy() { return pricingPolicy; }
        public Set<String> extras() { return extras; }
        public String specialRequests() { return specialRequests; }
        public BookingStatus status() { return state.status(); }
        public boolean allows(BookingAction action) { return state.allows(action); }
        public boolean cancellationIsUnpaid() { return state.cancellationIsUnpaid(); }
        public boolean reservesRoom() { return state.reservesRoom(); }
        public boolean includedInRevenue() { return state.includedInRevenue(); }
        public boolean includedInOccupancy() { return state.includedInOccupancy(); }
        public Money refund() { return refund; }
        public Optional<com.hotelhub.payment.Payments.PaymentGateway> originalProvider() { return Optional.ofNullable(originalProvider); }
        public Optional<String> transactionReference() { return Optional.ofNullable(transactionReference); }
        public void require(BookingAction action) {
            if (!state.allows(action)) throw new InvalidStateTransitionException("Action " + action + " is not allowed while booking is " + state.status());
        }
        public void apply(BookingAction action) {
            require(action);
            BookingStatus current = state.status();
            BookingStatus next = state.next(action, current);
            state = stateFor(next, current);
        }
        public void recordPayment(com.hotelhub.payment.Payments.PaymentGateway provider, String reference) {
            originalProvider = Objects.requireNonNull(provider); transactionReference = Objects.requireNonNull(reference);
        }
        public void recordRefund(Money amount) { refund = Objects.requireNonNull(amount); }
    }

    public static final class BookingBuilder {
        private Guest guest; private Room room; private LocalDate checkIn; private LocalDate checkOut;
        private boolean extraBed; private boolean airportPickup; private boolean lateCheckout;
        private String specialRequests = "";
        public BookingBuilder guest(Guest value) { guest = value; return this; }
        public BookingBuilder room(Room value) { room = value; return this; }
        public BookingBuilder dates(LocalDate in, LocalDate out) { checkIn = in; checkOut = out; return this; }
        public BookingBuilder extraBed() { extraBed = true; return this; }
        public BookingBuilder airportPickup() { airportPickup = true; return this; }
        public BookingBuilder lateCheckout() { lateCheckout = true; return this; }
        public BookingBuilder specialRequests(String value) { specialRequests = value == null ? "" : value; return this; }
        public BookingDraft build() {
            if (guest == null || room == null || checkIn == null || checkOut == null)
                throw new IllegalStateException("Guest, room, check-in and check-out are required");
            DateRange range = new DateRange(checkIn, checkOut);
            Set<String> extras = new LinkedHashSet<>();
            if (extraBed) extras.add("Extra bed");
            if (airportPickup) extras.add("Airport pickup");
            if (lateCheckout) extras.add("Late checkout");
            return new BookingDraft(guest, room, range, extraBed, airportPickup, lateCheckout, extras, specialRequests);
        }
    }
    public record BookingDraft(Guest guest, Room room, DateRange dates, boolean extraBed,
                               boolean airportPickup, boolean lateCheckout, Set<String> extras,
                               String specialRequests) {
        public BookingDraft { extras = Collections.unmodifiableSet(new LinkedHashSet<>(extras)); }
    }

    public static class HotelHubException extends RuntimeException {
        public HotelHubException(String message) { super(message); }
        public HotelHubException(String message, Throwable cause) { super(message, cause); }
    }
    public static final class InvalidEmailException extends HotelHubException { public InvalidEmailException(String m) { super(m); } }
    public static final class InvalidDateRangeException extends HotelHubException { public InvalidDateRangeException(String m) { super(m); } }
    public static final class RoomNotAvailableException extends HotelHubException { public RoomNotAvailableException(String m) { super(m); } }
    public static final class InvalidStateTransitionException extends HotelHubException { public InvalidStateTransitionException(String m) { super(m); } }
    public static final class BookingNotFoundException extends HotelHubException { public BookingNotFoundException(String m) { super(m); } }
    public static final class HousekeepingTaskNotFoundException extends HotelHubException { public HousekeepingTaskNotFoundException(String m) { super(m); } }
}
