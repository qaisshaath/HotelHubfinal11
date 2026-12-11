package com.hotelhub.report;

import com.hotelhub.domain.Domain.*;
import com.hotelhub.repository.Repositories.BookingRepository;
import com.hotelhub.repository.Repositories.RoomRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Locale;
import java.util.Objects;

/** Monthly report calculation and text export. */
public final class MonthlyReport {
    private final BookingRepository bookings;
    private final RoomRepository rooms;
    public MonthlyReport(BookingRepository bookings, RoomRepository rooms) {
        this.bookings = Objects.requireNonNull(bookings); this.rooms = Objects.requireNonNull(rooms);
    }
    public Report generate(YearMonth month) {
        DateRange monthRange = new DateRange(month.atDay(1), month.plusMonths(1).atDay(1));
        long roomNights = 0;
        BigDecimal revenue = BigDecimal.ZERO;
        for (Booking booking : bookings.all()) {
            if (booking.includedInOccupancy()) roomNights += booking.dates().nightsWithin(monthRange);
            if (YearMonth.from(booking.dates().checkIn()).equals(month)) {
                if (booking.includedInRevenue()) revenue = revenue.add(booking.total().amount());
                // Refunds are cash outflows for the booking month, including cancellations.
                revenue = revenue.subtract(booking.refund().amount());
            }
        }
        long capacity = (long) rooms.all().size() * month.lengthOfMonth();
        BigDecimal occupancy = capacity == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(roomNights).multiply(new BigDecimal("100"))
                    .divide(BigDecimal.valueOf(capacity), 2, java.math.RoundingMode.HALF_UP);
        return new Report(month, roomNights, capacity, occupancy, Money.of(revenue));
    }
    public void export(Report report, Path target) throws IOException { Files.writeString(target, report.asText()); }
    public record Report(YearMonth month, long roomNights, long capacityRoomNights,
                         BigDecimal occupancyPercent, Money revenue) {
        public String asText() {
            return "MONTHLY REPORT " + month + System.lineSeparator()
                    + "Booked room-nights: " + roomNights + " / " + capacityRoomNights + System.lineSeparator()
                    + "Occupancy rate: " + String.format(Locale.US, "%.2f%%", occupancyPercent) + System.lineSeparator()
                    + "Revenue: " + revenue + " USD" + System.lineSeparator();
        }
    }
}
