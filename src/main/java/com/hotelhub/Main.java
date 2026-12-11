package com.hotelhub;

import com.hotelhub.domain.Domain.Room;
import com.hotelhub.factory.RoomLoading.*;
import com.hotelhub.notification.Notifications.*;
import com.hotelhub.payment.Payments.*;
import com.hotelhub.pricing.Pricing.*;
import com.hotelhub.repository.Repositories.*;
import com.hotelhub.service.HotelService;
import com.hotelhub.ui.ConsoleApp;
import com.thirdparty.GlobalPayGateway;
import com.thirdparty.PayFastClient;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.*;

/** Composition root: creates concrete infrastructure and wires application dependencies. */
public final class Main {
    private Main() {}
    public record Context(HotelService service, EmailObserver email, SmsObserver sms, AuditObserver audit,
                          InMemoryHousekeepingRepository housekeeping) {}

    public static Context createContext(List<Room> rooms, Clock clock) {
        InMemoryBookingRepository bookings = new InMemoryBookingRepository();
        InMemoryRoomRepository roomRepository = new InMemoryRoomRepository(rooms);
        InMemoryHousekeepingRepository housekeeping = new InMemoryHousekeepingRepository();
        EventBus events = new EventBus();
        EmailObserver email = new EmailObserver();
        SmsObserver sms = new SmsObserver();
        AuditObserver audit = new AuditObserver();
        events.subscribe(email);
        events.subscribe(sms);
        events.subscribe(new HousekeepingObserver(housekeeping));
        events.subscribe(audit);
        PaymentGateway payFast = new PayFastAdapter(new PayFastClient());
        PaymentGateway globalPay = new GlobalPayAdapter(new GlobalPayGateway());
        GatewayRegistry registry = new GatewayRegistry(List.of(payFast, globalPay));
        HotelService service = new HotelService(bookings, roomRepository, housekeeping, clock, events, audit,
                registry, new StandardPricing(), new StandardRefundStrategy(), "PayFast");
        return new Context(service, email, sms, audit, housekeeping);
    }

    public static List<Room> loadRooms(Path file) throws IOException {
        Map<String, RoomFactory> factories = Map.of(
                "SINGLE", new SingleRoomFactory(), "DOUBLE", new DoubleRoomFactory(), "SUITE", new SuiteRoomFactory());
        return new RoomLoader(factories).load(file);
    }

    public static void main(String[] args) throws Exception {
        Path roomFile = Path.of(args.length > 0 ? args[0] : "rooms.txt");
        Context context = createContext(loadRooms(roomFile), Clock.systemDefaultZone());
        new ConsoleApp(context.service(), context.audit()).run();
    }
}
