package com.hotelhub.ui;

import com.hotelhub.AcceptanceRunner;
import com.hotelhub.command.Commands.*;
import com.hotelhub.domain.Domain.*;
import com.hotelhub.notification.Notifications.AuditObserver;
import com.hotelhub.pricing.Pricing.RamadanPricing;
import com.hotelhub.pricing.Pricing.StandardPricing;
import com.hotelhub.report.MonthlyReport;
import com.hotelhub.service.HotelService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/** Console interface for the three roles required by the assignment. */
public final class ConsoleApp {
    private final HotelService service;
    private final AuditObserver audit;
    private final Scanner input;
    private final CommandHistory history;

    public ConsoleApp(HotelService service, AuditObserver audit) {
        this(service, audit, new Scanner(System.in));
    }
    public ConsoleApp(HotelService service, AuditObserver audit, Scanner input) {
        this.service = Objects.requireNonNull(service); this.audit = Objects.requireNonNull(audit);
        this.input = Objects.requireNonNull(input); this.history = new CommandHistory(audit);
    }

    public void run() {
        System.out.println("=== HotelHub | Nablus Grand Hotel ===");
        boolean running = true;
        while (running) {
            System.out.println("\nSelect role: 1 Receptionist | 2 Housekeeping | 3 Manager | 4 Run acceptance scenarios | 0 Exit");
            String choice = read(" > ");
            try {
                switch (choice) {
                    case "1" -> receptionistMenu();
                    case "2" -> housekeepingMenu();
                    case "3" -> managerMenu();
                    case "4" -> AcceptanceRunner.runAll();
                    case "0" -> running = false;
                    default -> System.out.println("Unknown role selection.");
                }
            } catch (Exception ex) { showError(ex); }
        }
        System.out.println("HotelHub closed.");
    }

    private void receptionistMenu() {
        boolean back = false;
        while (!back) {
            System.out.println("\nRECEPTIONIST: 1 Rooms | 2 Create booking | 3 Pay | 4 Check-in | 5 Check-out | 6 Cancel | 7 No-show | 8 Bookings | 9 Undo | 10 Redo | 0 Back");
            String choice = read(" > ");
            try {
                switch (choice) {
                    case "1" -> service.rooms().forEach(System.out::println);
                    case "2" -> history.execute(new CreateBookingCommand(service, this::createBooking));
                    case "3" -> service.pay(chooseBooking());
                    case "4" -> history.execute(new CheckInCommand(service, chooseBooking()));
                    case "5" -> history.execute(new CheckOutCommand(service, chooseBooking()));
                    case "6" -> history.execute(new CancelBookingCommand(service, chooseBooking()));
                    case "7" -> service.noShow(chooseBooking());
                    case "8" -> listBookings();
                    case "9" -> history.undo();
                    case "10" -> history.redo();
                    case "0" -> back = true;
                    default -> System.out.println("Unknown receptionist option.");
                }
            } catch (Exception ex) { showError(ex); }
        }
    }

    private void housekeepingMenu() {
        boolean back = false;
        while (!back) {
            System.out.println("\nHOUSEKEEPING: 1 List tasks | 2 Mark room cleaned | 0 Back");
            String choice = read(" > ");
            try {
                switch (choice) {
                    case "1" -> { if (service.tasks().isEmpty()) System.out.println("No housekeeping tasks."); else service.tasks().forEach(System.out::println); }
                    case "2" -> service.cleanRoom(Integer.parseInt(read("Room number: ")));
                    case "0" -> back = true;
                    default -> System.out.println("Unknown housekeeping option.");
                }
            } catch (Exception ex) { showError(ex); }
        }
    }

    private void managerMenu() {
        boolean back = false;
        while (!back) {
            System.out.println("\nMANAGER: 1 Pricing policy | 2 Payment provider | 3 Monthly report | 4 Audit log | 0 Back");
            String choice = read(" > ");
            try {
                switch (choice) {
                    case "1" -> {
                        String policy = read("Enter STANDARD or RAMADAN: ").trim().toUpperCase(Locale.ROOT);
                        Map<String, com.hotelhub.pricing.Pricing.PricingStrategy> strategies = Map.of(
                                "STANDARD", new StandardPricing(), "RAMADAN", new RamadanPricing());
                        var selected = strategies.get(policy);
                        if (selected == null) throw new IllegalArgumentException("Unknown pricing policy: " + policy);
                        service.selectPricing(selected);
                    }
                    case "2" -> service.selectGateway(read("Enter PayFast or GlobalPay: "));
                    case "3" -> {
                        YearMonth month = YearMonth.parse(read("Month (YYYY-MM): "));
                        MonthlyReport reports = new MonthlyReport(service.bookingRepository(), service.roomRepository());
                        MonthlyReport.Report report = reports.generate(month);
                        System.out.print(report.asText());
                        Path output = Path.of("monthly-report-" + month + ".txt");
                        reports.export(report, output); System.out.println("Exported: " + output.toAbsolutePath());
                    }
                    case "4" -> audit.entries().forEach(System.out::println);
                    case "0" -> back = true;
                    default -> System.out.println("Unknown manager option.");
                }
            } catch (Exception ex) { showError(ex); }
        }
    }

    private Booking createBooking() {
        String name = read("Guest name: ");
        Email email = new Email(read("Guest email: "));
        String phone = read("Phone (leave blank if none): ");
        Membership membership = Membership.valueOf(read("Membership (REGULAR/SILVER/GOLD): ").trim().toUpperCase(Locale.ROOT));
        int roomNumber = Integer.parseInt(read("Room number: "));
        Room room = service.rooms().stream().filter(r -> r.number() == roomNumber).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown room " + roomNumber));
        LocalDate checkIn = LocalDate.parse(read("Check-in (YYYY-MM-DD): "));
        LocalDate checkOut = LocalDate.parse(read("Check-out (YYYY-MM-DD): "));
        BookingBuilder builder = new BookingBuilder()
                .guest(new Guest(name, email, phone.isBlank() ? Optional.empty() : Optional.of(phone), membership))
                .room(room).dates(checkIn, checkOut);
        if (yesNo("Extra bed?")) builder.extraBed();
        if (yesNo("Airport pickup?")) builder.airportPickup();
        if (yesNo("Late checkout?")) builder.lateCheckout();
        builder.specialRequests(read("Special requests (optional): "));
        Booking booking = service.create(builder);
        System.out.println("Created PENDING booking #" + booking.id() + " | Total " + booking.total() + " | Policy " + booking.pricingPolicy());
        return booking;
    }

    private Booking chooseBooking() { return service.find(Long.parseLong(read("Booking ID: "))); }
    private void listBookings() {
        if (service.bookings().isEmpty()) System.out.println("No bookings.");
        service.bookings().forEach(b -> System.out.println("#" + b.id() + " | " + b.guest().name() + " | room "
                + b.room().number() + " | " + b.status() + " | " + b.dates().checkIn() + " to " + b.dates().checkOut() + " | " + b.total()));
    }
    private boolean yesNo(String question) { return read(question + " (y/n): ").trim().equalsIgnoreCase("y"); }
    private String read(String prompt) { System.out.print(prompt); return input.hasNextLine() ? input.nextLine().trim() : "0"; }
    private void showError(Exception ex) { System.out.println("ERROR: " + Objects.toString(ex.getMessage(), ex.getClass().getSimpleName())); }
}
