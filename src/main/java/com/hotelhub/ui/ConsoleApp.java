package com.hotelhub.ui;

import com.hotelhub.AcceptanceRunner;
import com.hotelhub.command.Commands.*;
import com.hotelhub.domain.Domain.*;
import com.hotelhub.notification.Notifications.AuditObserver;
import com.hotelhub.pricing.Pricing.RamadanPricing;
import com.hotelhub.pricing.Pricing.StandardPricing;
import com.hotelhub.report.MonthlyReport;
import com.hotelhub.repository.Repositories.TaskStatus;
import com.hotelhub.service.HotelService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.function.Function;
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
            String choice = menuChoice();
            try {
                switch (choice) {
                    case "1" -> receptionistMenu();
                    case "2" -> housekeepingMenu();
                    case "3" -> managerMenu();
                    case "4" -> AcceptanceRunner.runAll();
                    case "0" -> running = false;
                    default -> System.out.println("Unknown role selection.");
                }
            } catch (InputCancelled ex) { System.out.println("Operation cancelled."); }
            catch (Exception ex) { showError(ex); }
        }
        System.out.println("HotelHub closed.");
    }

    private void receptionistMenu() {
        boolean back = false;
        while (!back) {
            System.out.println("\nRECEPTIONIST: 1 Rooms | 2 Create booking | 3 Pay | 4 Check-in | 5 Check-out | 6 Cancel | 7 No-show | 8 Bookings | 9 Undo | 10 Redo | 0 Back");
            String choice = menuChoice();
            try {
                switch (choice) {
                    case "1" -> listRooms();
                    case "2" -> createBooking();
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
            } catch (InputCancelled ex) { System.out.println("Operation cancelled."); }
            catch (Exception ex) { showError(ex); }
        }
    }

    private void housekeepingMenu() {
        boolean back = false;
        while (!back) {
            System.out.println("\nHOUSEKEEPING: 1 List tasks | 2 Mark room cleaned | 0 Back");
            String choice = menuChoice();
            try {
                switch (choice) {
                    case "1" -> { if (service.tasks().isEmpty()) System.out.println("No housekeeping tasks."); else service.tasks().forEach(System.out::println); }
                    case "2" -> cleanRoom();
                    case "0" -> back = true;
                    default -> System.out.println("Unknown housekeeping option.");
                }
            } catch (InputCancelled ex) { System.out.println("Operation cancelled."); }
            catch (Exception ex) { showError(ex); }
        }
    }

    private void managerMenu() {
        boolean back = false;
        while (!back) {
            System.out.println("\nMANAGER: 1 Pricing policy | 2 Payment provider | 3 Monthly report | 4 Audit log | 0 Back");
            String choice = menuChoice();
            try {
                switch (choice) {
                    case "1" -> {
                        String policy = pick("Pricing: 1 STANDARD | 2 RAMADAN: ", Map.of("1", "STANDARD", "2", "RAMADAN", "STANDARD", "STANDARD", "RAMADAN", "RAMADAN"));
                        Map<String, com.hotelhub.pricing.Pricing.PricingStrategy> strategies = Map.of(
                                "STANDARD", new StandardPricing(), "RAMADAN", new RamadanPricing());
                        var selected = strategies.get(policy);
                        if (selected == null) throw new IllegalArgumentException("Unknown pricing policy: " + policy);
                        service.selectPricing(selected);
                    }
                    case "2" -> service.selectGateway(pick("Provider: 1 PayFast | 2 GlobalPay: ", Map.of("1", "PayFast", "2", "GlobalPay", "PAYFAST", "PayFast", "GLOBALPAY", "GlobalPay")));
                    case "3" -> {
                        YearMonth month = retry("Month (YYYY-MM): ", value -> YearMonth.parse(digits(value)));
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
            } catch (InputCancelled ex) { System.out.println("Operation cancelled."); }
            catch (Exception ex) { showError(ex); }
        }
    }

    private void createBooking() throws Exception {
        System.out.println("\nCreate booking (type back to cancel at any prompt)");
        String name = retry("Guest name: ", value -> {
            if (value.isBlank()) throw new IllegalArgumentException("Guest name is required");
            return value;
        });
        Email email = retry("Guest email: ", Email::new);
        String phone = field("Phone (leave blank if none): ");
        Membership membership = Membership.valueOf(pick(
                "Membership: 1 REGULAR | 2 SILVER | 3 GOLD: ",
                Map.of("1", "REGULAR", "2", "SILVER", "3", "GOLD",
                        "REGULAR", "REGULAR", "SILVER", "SILVER", "GOLD", "GOLD")));
        LocalDate checkIn = retry("Check-in (YYYY-MM-DD or DD/MM/YYYY): ", value -> {
            LocalDate date = parseDate(value);
            if (date.isBefore(LocalDate.now(service.clock())))
                throw new IllegalArgumentException("Check-in cannot be before today.");
            return date;
        });
        LocalDate checkOut = retry("Check-out (YYYY-MM-DD or DD/MM/YYYY): ", value -> {
            LocalDate date = parseDate(value);
            new DateRange(checkIn, date);
            return date;
        });
        DateRange dates = new DateRange(checkIn, checkOut);
        List<Room> available = service.rooms().stream()
                .filter(room -> !room.isUnderMaintenance())
                .filter(room -> service.bookings().stream().noneMatch(booking ->
                        booking.room().number() == room.number() && booking.reservesRoom()
                                && booking.dates().overlaps(dates)))
                .toList();
        if (available.isEmpty()) {
            System.out.println("No rooms available for these dates. Please try another date range.");
            return;
        }
        System.out.println("Rooms available for selected dates:");
        available.forEach(System.out::println);
        Room room = retry("Room number: ", value -> {
            int number = Integer.parseInt(digits(value));
            return available.stream().filter(r -> r.number() == number).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Select a room from the available list"));
        });
        BookingBuilder builder = new BookingBuilder()
                .guest(new Guest(name, email, phone.isBlank() ? Optional.empty() : Optional.of(phone), membership))
                .room(room).dates(checkIn, checkOut);
        if (yesNo("Extra bed?")) builder.extraBed();
        if (yesNo("Airport pickup?")) builder.airportPickup();
        if (yesNo("Late checkout?")) builder.lateCheckout();
        builder.specialRequests(field("Special requests (optional): "));
        history.execute(new CreateBookingCommand(service, () -> {
            Booking booking = service.create(builder);
            System.out.println("Created PENDING booking #" + booking.id() + " | Total "
                    + booking.total() + " | Policy " + booking.pricingPolicy());
            return booking;
        }));
    }

    private Booking chooseBooking() {
        if (service.bookings().isEmpty()) {
            System.out.println("No bookings. Create a booking first.");
            throw new InputCancelled();
        }
        listBookings();
        return retry("Booking ID (or back): ", value -> service.find(Long.parseLong(digits(value))));
    }

    private void cleanRoom() {
        var pending = service.tasks().stream().filter(task -> task.status() == TaskStatus.PENDING).toList();
        if (pending.isEmpty()) {
            System.out.println("No pending housekeeping tasks.");
            return;
        }
        pending.forEach(System.out::println);
        retry("Room number (or back): ", value -> {
            service.cleanRoom(Integer.parseInt(digits(value)));
            return true;
        });
        System.out.println("Room cleaned successfully.");
    }
    private void listRooms() {
        List<Booking> bookings = service.bookings();
        for (Room room : service.rooms()) {
            boolean reserved = bookings.stream().anyMatch(booking ->
                    booking.room().number() == room.number() && booking.reservesRoom());
            String status = room.status().name();
            if (room.status() == RoomStatus.AVAILABLE && reserved) {
                status = "UNAVAILABLE";
            }
            System.out.println(room.number() + " " + room.typeName() + " [" + status + "]");
        }
    }

    private LocalDate parseDate(String value) {
        String normalized = digits(value).replace('/', '-');
        for (String pattern : List.of("uuuu-M-d", "d-M-uuuu")) {
            try {
                return LocalDate.parse(normalized, DateTimeFormatter.ofPattern(pattern, Locale.ROOT)
                        .withResolverStyle(ResolverStyle.STRICT));
            } catch (DateTimeParseException ignored) {
                // Try the other supported date order.
            }
        }
        throw new IllegalArgumentException("Invalid date. Enter YYYY-MM-DD or DD/MM/YYYY (day first).");
    }

    private void listBookings() {
        if (service.bookings().isEmpty()) System.out.println("No bookings.");
        service.bookings().forEach(b -> System.out.println("#" + b.id() + " | " + b.guest().name() + " | room "
                + b.room().number() + " | " + b.status() + " | " + b.dates().checkIn() + " to " + b.dates().checkOut() + " | " + b.total()));
    }
    private boolean yesNo(String question) {
        return pick(question + " (y/n): ", Map.of("Y", "Y", "YES", "Y", "N", "N", "NO", "N")).equals("Y");
    }

    private String pick(String prompt, Map<String, String> choices) {
        return retry(prompt, value -> {
            String selected = choices.get(digits(value).toUpperCase(Locale.ROOT));
            if (selected == null) throw new IllegalArgumentException("Invalid choice. Select one of the listed options.");
            return selected;
        });
    }

    private <T> T retry(String prompt, Function<String, T> parser) {
        while (true) {
            String value = field(prompt);
            try {
                return parser.apply(value);
            } catch (DateTimeParseException ex) {
                System.out.println("ERROR: Invalid date or month. Use the format shown in the prompt.");
            } catch (NumberFormatException ex) {
                System.out.println("ERROR: Enter a valid number.");
            } catch (RuntimeException ex) {
                showError(ex);
            }
        }
    }

    private String field(String prompt) {
        System.out.print(prompt);
        if (!input.hasNextLine()) throw new InputCancelled();
        String value = input.nextLine().trim();
        if (value.equalsIgnoreCase("back")) throw new InputCancelled();
        return value;
    }

    private String menuChoice() {
        System.out.print(" > ");
        if (!input.hasNextLine()) return "0";
        String value = digits(input.nextLine().trim());
        return value.equalsIgnoreCase("back") ? "0" : value;
    }

    private String digits(String value) {
        StringBuilder result = new StringBuilder();
        for (char c : value.toCharArray()) {
            if (c >= '\u0660' && c <= '\u0669') result.append((char) ('0' + c - '\u0660'));
            else if (c >= '\u06F0' && c <= '\u06F9') result.append((char) ('0' + c - '\u06F0'));
            else result.append(c);
        }
        return result.toString();
    }

    private static final class InputCancelled extends RuntimeException {}

    private void showError(Exception ex) {
        System.out.println("ERROR: " + Objects.toString(ex.getMessage(), ex.getClass().getSimpleName()));
    }
}
