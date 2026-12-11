package com.hotelhub.service;

import com.hotelhub.domain.Domain.*;
import com.hotelhub.notification.Notifications.*;
import com.hotelhub.payment.Payments.*;
import com.hotelhub.pricing.Pricing.*;
import com.hotelhub.repository.Repositories.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.hotelhub.domain.Domain.BookingAction.*;
import static com.hotelhub.domain.Domain.BookingStatus.*;

/** Application service: constructor-injected policies, repositories, clock, events and payment registry. */
public final class HotelService {
    private final BookingRepository bookings;
    private final RoomRepository rooms;
    private final HousekeepingRepository housekeeping;
    private final Clock clock;
    private final EventBus events;
    private final AuditObserver audit;
    private final GatewayRegistry gateways;
    private PricingStrategy pricing;
    private RefundStrategy refunds;
    private PaymentGateway selectedGateway;
    private long nextId = 1;

    public HotelService(BookingRepository bookings, RoomRepository rooms, HousekeepingRepository housekeeping,
                        Clock clock, EventBus events, AuditObserver audit, GatewayRegistry gateways,
                        PricingStrategy pricing, RefundStrategy refunds, String initialGateway) {
        this.bookings = Objects.requireNonNull(bookings); this.rooms = Objects.requireNonNull(rooms);
        this.housekeeping = Objects.requireNonNull(housekeeping); this.clock = Objects.requireNonNull(clock);
        this.events = Objects.requireNonNull(events); this.audit = Objects.requireNonNull(audit);
        this.gateways = Objects.requireNonNull(gateways); this.pricing = Objects.requireNonNull(pricing);
        this.refunds = Objects.requireNonNull(refunds); this.selectedGateway = gateways.byName(initialGateway);
    }

    public synchronized Booking create(BookingBuilder builder) {
        BookingDraft draft = builder.build();
        Room room = rooms.byNumber(draft.room().number()).orElseThrow(() -> new IllegalArgumentException("Room does not belong to this hotel"));
        if (room.isUnderMaintenance()) throw new RoomNotAvailableException("Room " + room.number() + " is under maintenance and cannot be booked");
        for (Booking existing : bookings.all()) {
            if (existing.room().number() == room.number() && existing.reservesRoom() && existing.dates().overlaps(draft.dates()))
                throw new RoomNotAvailableException("Room " + room.number() + " is not available for overlapping dates");
        }
        PriceCalculator calculator = new RoomPrice(room, draft.dates().nights());
        if (draft.extraBed()) calculator = new ExtraBedDecorator(calculator, draft.dates().nights());
        if (draft.airportPickup()) calculator = new AirportPickupDecorator(calculator);
        if (draft.lateCheckout()) calculator = new LateCheckoutDecorator(calculator);
        Money total = pricing.total(calculator.subtotal(), draft.guest(), draft.dates());
        Booking booking = new Booking(nextId++, draft.guest(), room, draft.dates(), total,
                pricing.name(), draft.extras(), draft.specialRequests());
        bookings.save(booking);
        audit.record("Booking #" + booking.id() + " CREATED");
        return booking;
    }

    public synchronized void pay(Booking booking) throws PaymentDeclinedException {
        booking.require(PAY);
        String transaction = selectedGateway.charge(booking.total(), "BOOKING-" + booking.id());
        booking.recordPayment(selectedGateway, transaction);
        booking.apply(PAY);
        events.publish(new BookingEvent(booking, "CONFIRMED", "payment via " + selectedGateway.name()));
    }

    public synchronized void checkIn(Booking booking) {
        booking.require(CHECK_IN);
        if (!LocalDate.now(clock).equals(booking.dates().checkIn()))
            throw new InvalidStateTransitionException("Check-in is only allowed on the exact check-in date " + booking.dates().checkIn());
        if (!booking.room().canCheckIn())
            throw new RoomNotAvailableException("Room " + booking.room().number() + " is " + booking.room().status() + "; it must be AVAILABLE to check in");
        booking.room().markOccupied();
        booking.apply(CHECK_IN);
        events.publish(new BookingEvent(booking, "CHECKED_IN", ""));
    }

    public synchronized void checkOut(Booking booking) {
        booking.require(CHECK_OUT);
        booking.apply(CHECK_OUT);
        booking.room().markDirty();
        events.publish(new BookingEvent(booking, "CHECKED_OUT", "room marked DIRTY"));
    }

    public synchronized void cancel(Booking booking) throws PaymentDeclinedException {
        booking.require(CANCEL);
        if (booking.cancellationIsUnpaid()) {
            booking.recordRefund(Money.of("0.00"));
            booking.apply(CANCEL);
            events.publish(new BookingEvent(booking, "CANCELLED", "unpaid; no refund"));
            return;
        }
        long days = ChronoUnit.DAYS.between(LocalDate.now(clock), booking.dates().checkIn());
        Money refund = refunds.refund(booking.total(), booking.guest(), days);
        if (refund.amount().signum() > 0) {
            PaymentGateway provider = booking.originalProvider().orElseThrow(() -> new IllegalStateException("Original payment provider is missing"));
            String reference = booking.transactionReference().orElseThrow(() -> new IllegalStateException("Original payment reference is missing"));
            provider.refund(reference, refund);
        }
        booking.recordRefund(refund);
        booking.apply(CANCEL);
        events.publish(new BookingEvent(booking, "CANCELLED", "refund " + refund));
    }

    public synchronized void noShow(Booking booking) {
        booking.require(com.hotelhub.domain.Domain.BookingAction.NO_SHOW);
        if (LocalDate.now(clock).isBefore(booking.dates().checkIn()))
            throw new InvalidStateTransitionException("NO_SHOW is only allowed on or after the check-in date");
        booking.apply(com.hotelhub.domain.Domain.BookingAction.NO_SHOW);
        events.publish(new BookingEvent(booking, "NO_SHOW", "no refund"));
    }

    public synchronized void cleanRoom(int roomNumber) {
        HousekeepingTask task = housekeeping.pendingForRoom(roomNumber)
                .orElseThrow(() -> new HousekeepingTaskNotFoundException("No pending housekeeping task for room " + roomNumber));
        Room room = rooms.byNumber(roomNumber).orElseThrow(() -> new IllegalArgumentException("Unknown room " + roomNumber));
        room.markAvailable(); task.complete();
        audit.record("Housekeeping completed for room " + roomNumber + " / booking #" + task.bookingId());
    }

    public synchronized void undoCheckOut(Booking booking) {
        booking.require(com.hotelhub.domain.Domain.BookingAction.UNDO_CHECK_OUT);
        boolean pendingTaskExists = housekeeping.all().stream().anyMatch(task ->
                task.bookingId() == booking.id() && task.status() == TaskStatus.PENDING);
        if (!pendingTaskExists || booking.room().status() != RoomStatus.DIRTY)
            throw new InvalidStateTransitionException("Check-out cannot be undone after housekeeping has completed the room or the cleaning task is no longer pending");
        housekeeping.removeForBooking(booking.id());
        booking.room().markOccupied(); booking.apply(UNDO_CHECK_OUT);
        events.publish(new BookingEvent(booking, "CHECKED_IN", "checkout undone; housekeeping task removed"));
    }

    public synchronized void undoCheckIn(Booking booking) {
        booking.require(com.hotelhub.domain.Domain.BookingAction.UNDO_CHECK_IN);
        booking.room().markAvailable(); booking.apply(UNDO_CHECK_IN);
        events.publish(new BookingEvent(booking, "CONFIRMED", "check-in undone"));
    }

    public synchronized void undoPendingCancellation(Booking booking, BookingStatus previous) {
        booking.require(com.hotelhub.domain.Domain.BookingAction.UNDO_CANCEL);
        if (booking.refund().amount().signum() > 0)
            throw new InvalidStateTransitionException("Cancellation cannot be undone after a refund has been paid");
        booking.apply(com.hotelhub.domain.Domain.BookingAction.UNDO_CANCEL);
        events.publish(new BookingEvent(booking, previous.name(), "unpaid cancellation undone"));
    }

    public synchronized void removePendingBooking(Booking booking) {
        booking.require(com.hotelhub.domain.Domain.BookingAction.REMOVE_PENDING);
        bookings.remove(booking.id());
        audit.record("Booking #" + booking.id() + " creation undone");
    }

    public synchronized Booking find(long id) { return bookings.find(id).orElseThrow(() -> new BookingNotFoundException("Booking not found: " + id)); }
    public synchronized List<Booking> bookings() { return bookings.all(); }
    public List<Room> rooms() { return rooms.all(); }
    public List<HousekeepingTask> tasks() { return housekeeping.all(); }
    public void selectPricing(PricingStrategy strategy) { pricing = Objects.requireNonNull(strategy); audit.record("Pricing policy set to " + pricing.name()); }
    public void selectGateway(String name) { selectedGateway = gateways.byName(name); audit.record("Payment provider set to " + selectedGateway.name()); }
    public String pricingPolicyName() { return pricing.name(); }
    public String paymentProviderName() { return selectedGateway.name(); }
    public AuditObserver audit() { return audit; }
    public Clock clock() { return clock; }
    public BookingRepository bookingRepository() { return bookings; }
    public RoomRepository roomRepository() { return rooms; }
    public HousekeepingRepository housekeepingRepository() { return housekeeping; }
}
