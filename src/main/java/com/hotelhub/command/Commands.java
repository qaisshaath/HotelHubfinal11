package com.hotelhub.command;

import com.hotelhub.domain.Domain.*;
import com.hotelhub.service.HotelService;
import com.hotelhub.notification.Notifications.AuditObserver;
import java.util.*;
import java.util.function.Supplier;

/** Command pattern: receptionist actions with multi-level undo and redo. */
public final class Commands {
    private Commands() {}
    public interface Command { void execute() throws Exception; void undo() throws Exception; String name(); }

    public static final class CreateBookingCommand implements Command {
        private final HotelService service; private final Supplier<Booking> creator; private Booking created;
        public CreateBookingCommand(HotelService service, Supplier<Booking> creator) { this.service = Objects.requireNonNull(service); this.creator = Objects.requireNonNull(creator); }
        public String name() { return "Create booking"; }
        public void execute() { created = creator.get(); }
        public void undo() { if (created == null) throw new InvalidStateTransitionException("Booking has not been created"); service.removePendingBooking(created); }
        public Booking createdBooking() { return created; }
    }

    public static final class CheckInCommand implements Command {
        private final HotelService service; private final Booking booking;
        public CheckInCommand(HotelService service, Booking booking) { this.service = service; this.booking = booking; }
        public String name() { return "Check-in booking #" + booking.id(); }
        public void execute() { service.checkIn(booking); }
        public void undo() { service.undoCheckIn(booking); }
    }
    public static final class CheckOutCommand implements Command {
        private final HotelService service; private final Booking booking;
        public CheckOutCommand(HotelService service, Booking booking) { this.service = service; this.booking = booking; }
        public String name() { return "Check-out booking #" + booking.id(); }
        public void execute() { service.checkOut(booking); }
        public void undo() { service.undoCheckOut(booking); }
    }
    public static final class CancelBookingCommand implements Command {
        private final HotelService service; private final Booking booking; private BookingStatus previous;
        public CancelBookingCommand(HotelService service, Booking booking) { this.service = service; this.booking = booking; }
        public String name() { return "Cancel booking #" + booking.id(); }
        public void execute() throws Exception { previous = booking.status(); service.cancel(booking); }
        public void undo() { service.undoPendingCancellation(booking, previous); }
    }

    public static final class CommandHistory {
        private final Deque<Command> undoStack = new ArrayDeque<>();
        private final Deque<Command> redoStack = new ArrayDeque<>();
        private final AuditObserver audit;
        public CommandHistory(AuditObserver audit) { this.audit = Objects.requireNonNull(audit); }
        public void execute(Command command) throws Exception {
            command.execute(); undoStack.push(command); redoStack.clear(); audit.record("COMMAND EXECUTED: " + command.name());
        }
        public void undo() throws Exception {
            if (undoStack.isEmpty()) throw new InvalidStateTransitionException("Nothing to undo");
            Command command = undoStack.peek();
            try {
                command.undo(); undoStack.pop(); redoStack.push(command); audit.record("UNDO: " + command.name());
            } catch (Exception ex) {
                audit.record("UNDO REFUSED: " + command.name() + " | " + Objects.toString(ex.getMessage(), ""));
                throw ex;
            }
        }
        public void redo() throws Exception {
            if (redoStack.isEmpty()) throw new InvalidStateTransitionException("Nothing to redo");
            Command command = redoStack.peek();
            try {
                command.execute(); redoStack.pop(); undoStack.push(command); audit.record("REDO: " + command.name());
            } catch (Exception ex) {
                audit.record("REDO FAILED: " + command.name() + " | " + Objects.toString(ex.getMessage(), ""));
                throw ex;
            }
        }
        public int undoDepth() { return undoStack.size(); }
        public int redoDepth() { return redoStack.size(); }
    }
}
