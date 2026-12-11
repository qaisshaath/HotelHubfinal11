package com.hotelhub;

import com.hotelhub.command.Commands.*;
import com.hotelhub.domain.Domain.*;
import com.hotelhub.notification.Notifications.AuditObserver;
import com.hotelhub.payment.Payments.PaymentDeclinedException;
import com.hotelhub.pricing.Pricing.RamadanPricing;
import com.hotelhub.report.MonthlyReport;
import com.hotelhub.service.HotelService;
import com.hotelhub.repository.Repositories.*;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

/** Executes the real application services for all Appendix A acceptance scenarios. */
public final class AcceptanceRunner {
    private AcceptanceRunner() {}
    private static int passed;
    private static int failed;
    private static final int YEAR = 2027;

    private static Main.Context context(LocalDate today) throws Exception {
        return Main.createContext(Main.loadRooms(Path.of("rooms.txt")),
                Clock.fixed(today.atStartOfDay(ZoneId.of("UTC")).toInstant(), ZoneId.of("UTC")));
    }
    private static Guest guest(Membership membership, boolean phone) {
        return new Guest(membership.name() + " Guest", new Email(membership.name().toLowerCase(Locale.ROOT) + "@example.com"),
                phone ? Optional.of("0599000000") : Optional.empty(), membership);
    }
    private static Room room(HotelService service, int number) {
        return service.rooms().stream().filter(r -> r.number() == number).findFirst().orElseThrow();
    }
    private static Booking booking(HotelService service, Membership membership, int roomNumber,
                                   LocalDate in, LocalDate out, boolean bed, boolean pickup, boolean late,
                                   boolean phone) {
        BookingBuilder b = new BookingBuilder().guest(guest(membership, phone)).room(room(service, roomNumber)).dates(in, out);
        if (bed) b.extraBed(); if (pickup) b.airportPickup(); if (late) b.lateCheckout();
        return service.create(b);
    }
    private static void scenario(String id, String expected, Supplier<String> action) {
        try {
            String tagged = action.get();
            boolean ok = tagged.startsWith("PASS|");
            String actual = tagged.contains("|") ? tagged.substring(tagged.indexOf('|') + 1) : tagged;
            if (ok) passed++; else failed++;
            System.out.printf(Locale.ROOT, "%-3s | expected: %-42s | actual: %-54s | %s%n", id, expected, actual, ok ? "PASS" : "FAIL");
        } catch (Throwable ex) {
            failed++;
            String actual = ex.getClass().getSimpleName() + ": " + Objects.toString(ex.getMessage(), "");
            System.out.printf(Locale.ROOT, "%-3s | expected: %-42s | actual: %-54s | FAIL%n", id, expected, actual);
        }
    }
    private static String pass(String actual) { return "PASS|" + actual; }
    private static String fail(String actual) { return "FAIL|" + actual; }
    private static String eq(Money actual, String expected) {
        String result = "actual amount=" + actual;
        return actual.amount().compareTo(new BigDecimal(expected)) == 0 ? pass(result) : fail(result);
    }
    private static String yes(boolean value) { return value ? pass("verified condition=true") : fail("verified condition=false"); }
    private static String yes(String actual, boolean value) { return value ? pass(actual) : fail(actual); }
    private static String rejects(Runnable action, Class<? extends RuntimeException> type) {
        try { action.run(); return fail("operation was accepted; expected " + type.getSimpleName()); }
        catch (RuntimeException ex) { return type.isInstance(ex) ? pass("rejected with " + ex.getClass().getSimpleName()) : fail("rejected with wrong exception " + ex.getClass().getSimpleName()); }
    }

    public static int runAll() throws Exception {
        passed = 0; failed = 0;
        System.out.println("\n=== HotelHub Acceptance Scenarios (Appendix A) ===");
        LocalDate mar1 = LocalDate.of(YEAR, 3, 1);
        LocalDate mar10 = LocalDate.of(YEAR, 3, 10);
        LocalDate mar13 = LocalDate.of(YEAR, 3, 13);

        scenario("P1", "174.00", () -> {
            try { var c = context(mar1); var b = booking(c.service(), Membership.REGULAR, 101, mar10, mar13, false, false, false, false); return eq(b.total(), "174.00"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("P2", "231.42", () -> {
            try { var c = context(LocalDate.of(YEAR, 11, 1)); var b = booking(c.service(), Membership.SILVER, 201,
                    LocalDate.of(YEAR,11,5), LocalDate.of(YEAR,11,7), true, false, false, false); return eq(b.total(), "231.42"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("P3", "1702.56", () -> {
            try { var c = context(LocalDate.of(YEAR,6,1)); var b = booking(c.service(), Membership.GOLD, 301,
                    LocalDate.of(YEAR,7,1), LocalDate.of(YEAR,7,9), false, true, true, false); return eq(b.total(), "1702.56"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("P4", "266.22", () -> {
            try { var c = context(LocalDate.of(YEAR,2,1)); c.service().selectPricing(new RamadanPricing());
                var b = booking(c.service(), Membership.REGULAR, 201, LocalDate.of(YEAR,2,15), LocalDate.of(YEAR,2,18), false,false,false,false);
                return eq(b.total(), "266.22"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("P5", "231.42 unchanged after policy switch", () -> {
            try { var c = context(LocalDate.of(YEAR,11,1)); var b = booking(c.service(), Membership.SILVER, 201,
                    LocalDate.of(YEAR,11,5), LocalDate.of(YEAR,11,7), true,false,false,false);
                c.service().selectPricing(new RamadanPricing()); return eq(b.total(), "231.42"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        scenario("Y1", "PayFast succeeds; CONFIRMED", () -> {
            try { var c = context(mar10); var b = booking(c.service(), Membership.REGULAR,101,mar10,mar13,false,false,false,false);
                c.service().pay(b); return yes("status=" + b.status() + "; provider=" + b.originalProvider().map(p -> p.name()).orElse("none"), b.status() == BookingStatus.CONFIRMED); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        final Main.Context[] yContext = new Main.Context[1];
        final Booking[] yBooking = new Booking[1];
        scenario("Y2", "GlobalPay declines; PENDING", () -> {
            try { yContext[0] = context(LocalDate.of(YEAR,11,1)); yBooking[0] = booking(yContext[0].service(), Membership.REGULAR,301,
                    LocalDate.of(YEAR,11,1), LocalDate.of(YEAR,11,21),false,false,false,false);
                if (!eq(yBooking[0].total(),"3784.50").startsWith("PASS|")) return fail("incorrect price " + yBooking[0].total());
                yContext[0].service().selectGateway("GlobalPay");
                try { yContext[0].service().pay(yBooking[0]); return "payment unexpectedly succeeded"; }
                catch (PaymentDeclinedException expected) { return yes("status=" + yBooking[0].status() + "; GlobalPay declined", yBooking[0].status() == BookingStatus.PENDING); }
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("Y3", "PayFast retry succeeds; CONFIRMED", () -> {
            try { yContext[0].service().selectGateway("PayFast"); yContext[0].service().pay(yBooking[0]);
                return yes("status=" + yBooking[0].status() + "; provider=" + yBooking[0].originalProvider().map(p -> p.name()).orElse("none"), yBooking[0].status() == BookingStatus.CONFIRMED); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        scenario("R1", "174.00 refund (100%)", () -> refundScenario(mar1, 101, Membership.REGULAR, mar10, mar13, "174.00"));
        scenario("R2", "87.00 refund (50%)", () -> refundScenario(LocalDate.of(YEAR,3,6),101,Membership.REGULAR,mar10,mar13,"87.00"));
        scenario("R3", "0.00 refund (0%)", () -> refundScenario(LocalDate.of(YEAR,3,9),101,Membership.REGULAR,mar10,mar13,"0.00"));
        scenario("R4", "1702.56 GOLD refund (100%)", () -> {
            try { var c = context(LocalDate.of(YEAR,6,30)); var b = booking(c.service(),Membership.GOLD,301,
                    LocalDate.of(YEAR,7,1),LocalDate.of(YEAR,7,9),false,true,true,false); c.service().pay(b); c.service().cancel(b);
                return eq(b.refund(),"1702.56"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("R5", "PENDING cancelled; no refund", () -> {
            try { var c=context(mar1); var b=booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false);
                c.service().cancel(b); return yes("status=" + b.status() + "; refund=" + b.refund(), b.status()==BookingStatus.CANCELLED && b.refund().amount().signum()==0); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        scenario("L1", "overlapping booking rejected", () -> {
            try { var c=context(mar1); booking(c.service(),Membership.REGULAR,201,mar10,mar13,false,false,false,false);
                return rejects(() -> booking(c.service(),Membership.REGULAR,201,LocalDate.of(YEAR,3,12),LocalDate.of(YEAR,3,14),false,false,false,false), RoomNotAvailableException.class); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("L2", "same-day checkout/check-in date accepted", () -> {
            try { var c=context(mar1); booking(c.service(),Membership.REGULAR,201,mar10,mar13,false,false,false,false);
                var b=booking(c.service(),Membership.REGULAR,201,mar13,LocalDate.of(YEAR,3,15),false,false,false,false);
                return yes("status=" + b.status() + "; same-day next booking accepted", b.status()==BookingStatus.PENDING); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("L3", "maintenance room rejected", () -> {
            try { var c=context(mar1); return rejects(() -> booking(c.service(),Membership.REGULAR,302,mar10,mar13,false,false,false,false),RoomNotAvailableException.class); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("L4", "PENDING check-in rejected", () -> {
            try { var c=context(mar10); var b=booking(c.service(),Membership.REGULAR,201,mar10,mar13,false,false,false,false);
                return rejects(() -> c.service().checkIn(b),InvalidStateTransitionException.class); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        final Main.Context[] lContext = new Main.Context[1]; final Booking[] lBooking = new Booking[1];
        scenario("L5", "full lifecycle, DIRTY room, task, notices and audit", () -> {
            try { lContext[0]=context(mar10); lBooking[0]=booking(lContext[0].service(),Membership.REGULAR,201,mar10,mar13,false,false,false,true);
                lContext[0].service().pay(lBooking[0]); lContext[0].service().checkIn(lBooking[0]); lContext[0].service().checkOut(lBooking[0]);
                boolean ok=lBooking[0].status()==BookingStatus.CHECKED_OUT && lBooking[0].room().status()==RoomStatus.DIRTY
                    && lContext[0].service().tasks().stream().anyMatch(t->t.bookingId()==lBooking[0].id())
                    && lContext[0].email().sentMessages().size()==3 && lContext[0].sms().sentMessages().size()==3
                    && lContext[0].audit().entries().stream().anyMatch(x->x.contains("CHECKED_OUT"));
                return yes("status=" + lBooking[0].status() + "; room=" + lBooking[0].room().status()
                        + "; tasks=" + lContext[0].service().tasks().size() + "; emails=" + lContext[0].email().sentMessages().size()
                        + "; SMS=" + lContext[0].sms().sentMessages().size() + "; audit=" + lContext[0].audit().entries().size(), ok); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("L6", "room AVAILABLE; housekeeping task completed", () -> {
            try { lContext[0].service().cleanRoom(201);
                return yes("room=" + lBooking[0].room().status() + "; completedTasks=" + lContext[0].service().tasks().stream()
                        .filter(t->t.bookingId()==lBooking[0].id() && t.status()==TaskStatus.COMPLETED).count(),
                        lBooking[0].room().status()==RoomStatus.AVAILABLE && lContext[0].service().tasks().stream()
                        .anyMatch(t->t.bookingId()==lBooking[0].id() && t.status()==TaskStatus.COMPLETED)); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("L7", "email sent; no SMS without phone", () -> {
            try { var c=context(mar10); var b=booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false); c.service().pay(b);
                return yes("emails=" + c.email().sentMessages().size() + "; SMS=" + c.sms().sentMessages().size(), c.email().sentMessages().size()==1 && c.sms().sentMessages().isEmpty()); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("L8", "invalid email rejected", () -> {
            try { new Email("ahmad.mail.com"); return "invalid email accepted"; }
            catch (InvalidEmailException expected) { return pass("rejected with InvalidEmailException"); }
        });

        final Main.Context[] uContext = new Main.Context[1]; final Booking[] uBooking = new Booking[1]; final CommandHistory[] uHistory = new CommandHistory[1];
        scenario("U1", "undo checkout restores CHECKED_IN/OCCUPIED; task removed", () -> {
            try { uContext[0]=context(mar10); uBooking[0]=booking(uContext[0].service(),Membership.REGULAR,201,mar10,mar13,false,false,false,false);
                uContext[0].service().pay(uBooking[0]); uContext[0].service().checkIn(uBooking[0]);
                uHistory[0]=new CommandHistory(uContext[0].audit()); uHistory[0].execute(new CheckOutCommand(uContext[0].service(),uBooking[0]));
                uHistory[0].undo(); long pendingTasks = uContext[0].service().tasks().stream().filter(t->t.bookingId()==uBooking[0].id() && t.status()==TaskStatus.PENDING).count();
                return yes("status=" + uBooking[0].status() + "; room=" + uBooking[0].room().status() + "; pendingTasks=" + pendingTasks,
                    uBooking[0].status()==BookingStatus.CHECKED_IN && uBooking[0].room().status()==RoomStatus.OCCUPIED && pendingTasks==0); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("U2", "redo checkout restores CHECKED_OUT/DIRTY; task created", () -> {
            try { uHistory[0].redo(); long pendingTasks = uContext[0].service().tasks().stream().filter(t->t.bookingId()==uBooking[0].id() && t.status()==TaskStatus.PENDING).count();
                return yes("status=" + uBooking[0].status() + "; room=" + uBooking[0].room().status() + "; pendingTasks=" + pendingTasks,
                    uBooking[0].status()==BookingStatus.CHECKED_OUT && uBooking[0].room().status()==RoomStatus.DIRTY && pendingTasks>0); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("U3", "undo refused after refund already paid", () -> {
            try { var c=context(mar1); var b=booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false);
                c.service().pay(b); var h=new CommandHistory(c.audit()); h.execute(new CancelBookingCommand(c.service(),b));
                boolean refused = false;
                try { h.undo(); } catch (InvalidStateTransitionException expected) { refused = true; }
                return refused && b.refund().amount().compareTo(new BigDecimal("174.00"))==0 ? pass("undo refused; refund=" + b.refund() + "; audit=" + c.audit().entries().stream().filter(x -> x.contains("UNDO REFUSED")).count()) : fail("undo was not correctly refused"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        System.out.println("--- Additional rule checks (not Appendix A) ---");
        scenario("X1", "NO_SHOW only on/after check-in; no refund", () -> {
            try { var c=context(mar10); var b=booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false); c.service().pay(b); c.service().noShow(b);
                return yes("status=" + b.status() + "; refund=" + b.refund(), b.status()==BookingStatus.NO_SHOW && b.refund().amount().signum()==0); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X2", "dirty room cannot check-in", () -> {
            try { var c=context(mar10); var b=booking(c.service(),Membership.REGULAR,201,mar10,mar13,false,false,false,false);
                c.service().pay(b); b.room().markDirty();
                return rejects(() -> c.service().checkIn(b),RoomNotAvailableException.class); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X3", "monthly room-night overlap counted (2 nights in March)", () -> {
            try { var c=context(mar1); var b=booking(c.service(),Membership.REGULAR,101,LocalDate.of(YEAR,2,27),LocalDate.of(YEAR,3,3),false,false,false,false);
                c.service().pay(b); MonthlyReport.Report report=new MonthlyReport(c.service().bookingRepository(),c.service().roomRepository()).generate(YearMonth.of(YEAR,3));
                return yes("roomNights in March=" + report.roomNights(), report.roomNights()==2); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X4", "refund uses original GlobalPay adapter", () -> {
            try { var c=context(mar1); var b=booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false);
                c.service().selectGateway("GlobalPay"); c.service().pay(b); c.service().selectGateway("PayFast"); c.service().cancel(b);
                return yes("originalProvider=" + b.originalProvider().map(p -> p.name()).orElse("none") + "; refund=" + b.refund(), b.originalProvider().map(p -> p.name().equals("GlobalPay")).orElse(false) && b.refund().amount().compareTo(new BigDecimal("174.00"))==0); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X5", "no-show before check-in date rejected", () -> {
            try { var c=context(LocalDate.of(YEAR,3,9)); var b=booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false);
                c.service().pay(b); return rejects(() -> c.service().noShow(b), InvalidStateTransitionException.class); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X6", "pending booking creation command undo removes booking", () -> {
            try { var c=context(mar1); final Booking[] created = new Booking[1];
                CommandHistory history = new CommandHistory(c.audit());
                history.execute(new CreateBookingCommand(c.service(), () -> created[0] = booking(c.service(),Membership.REGULAR,101,mar10,mar13,false,false,false,false)));
                history.undo();
                return yes("remainingBookings=" + c.service().bookings().size(), c.service().bookings().isEmpty()); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X7", "monthly report shows paid revenue and exports text", () -> {
            Path temp = null;
            try {
                var c = context(mar1);
                var b = booking(c.service(), Membership.REGULAR, 101, mar10, mar13, false, false, false, false);
                c.service().pay(b);
                MonthlyReport reports = new MonthlyReport(c.service().bookingRepository(), c.service().roomRepository());
                MonthlyReport.Report report = reports.generate(YearMonth.of(YEAR, 3));
                temp = Files.createTempFile("hotelhub-monthly-", ".txt");
                reports.export(report, temp);
                String text = Files.readString(temp);
                boolean ok = report.revenue().amount().compareTo(new BigDecimal("174.00")) == 0 && text.contains("Revenue: 174.00 USD");
                return yes("revenue=" + report.revenue() + "; exportContainsRevenue=" + text.contains("Revenue: 174.00 USD"), ok);
            } catch (Exception e) { throw new RuntimeException(e); }
            finally { if (temp != null) try { Files.deleteIfExists(temp); } catch (Exception ignored) { } }
        });
        scenario("X8", "undo checkout is refused after housekeeping completed", () -> {
            try {
                var c = context(mar10);
                var b = booking(c.service(), Membership.REGULAR, 201, mar10, mar13, false, false, false, false);
                c.service().pay(b); c.service().checkIn(b);
                CommandHistory history = new CommandHistory(c.audit());
                history.execute(new CheckOutCommand(c.service(), b));
                c.service().cleanRoom(201);
                boolean refused = false;
                try { history.undo(); } catch (InvalidStateTransitionException expected) { refused = true; }
                return yes("undoRefused=" + refused + "; status=" + b.status() + "; room=" + b.room().status(),
                        refused && b.status() == BookingStatus.CHECKED_OUT && b.room().status() == RoomStatus.AVAILABLE);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X9", "undo check-in returns booking to CONFIRMED and room AVAILABLE", () -> {
            try {
                var c = context(mar10);
                var b = booking(c.service(), Membership.REGULAR, 201, mar10, mar13, false, false, false, false);
                c.service().pay(b);
                CommandHistory history = new CommandHistory(c.audit());
                history.execute(new CheckInCommand(c.service(), b)); history.undo();
                return yes("status=" + b.status() + "; room=" + b.room().status(),
                        b.status() == BookingStatus.CONFIRMED && b.room().status() == RoomStatus.AVAILABLE);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        scenario("X10", "undo unpaid pending cancellation restores PENDING", () -> {
            try {
                var c = context(mar1);
                var b = booking(c.service(), Membership.REGULAR, 101, mar10, mar13, false, false, false, false);
                CommandHistory history = new CommandHistory(c.audit());
                history.execute(new CancelBookingCommand(c.service(), b)); history.undo();
                return yes("status=" + b.status() + "; refund=" + b.refund(),
                        b.status() == BookingStatus.PENDING && b.refund().amount().signum() == 0);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        System.out.println("\nAcceptance result: " + passed + " PASS, " + failed + " FAIL, total " + (passed + failed));
        return failed;
    }

    private static String refundScenario(LocalDate today, int roomNumber, Membership membership,
                                         LocalDate in, LocalDate out, String expected) {
        try { var c=context(today); var b=booking(c.service(),membership,roomNumber,in,out,false,false,false,false);
            c.service().pay(b); c.service().cancel(b); return eq(b.refund(), expected); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
}
