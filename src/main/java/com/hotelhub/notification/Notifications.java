package com.hotelhub.notification;

import com.hotelhub.domain.Domain.Booking;
import com.hotelhub.repository.Repositories.HousekeepingRepository;
import com.hotelhub.repository.Repositories.HousekeepingTask;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Observer event publisher and independent event listeners. */
public final class Notifications {
    private Notifications() {}
    public record BookingEvent(Booking booking, String action, String detail) {
        public BookingEvent { Objects.requireNonNull(booking); Objects.requireNonNull(action); detail = detail == null ? "" : detail; }
    }
    public interface BookingObserver { void onEvent(BookingEvent event); }
    public static final class EventBus {
        private final List<BookingObserver> observers = new CopyOnWriteArrayList<>();
        public void subscribe(BookingObserver observer) { observers.add(Objects.requireNonNull(observer)); }
        public void publish(BookingEvent event) { observers.forEach(observer -> observer.onEvent(event)); }
        public int observerCount() { return observers.size(); }
    }
    public static final class EmailObserver implements BookingObserver {
        private final List<String> sent = new ArrayList<>();
        public void onEvent(BookingEvent e) {
            String message = e.booking().guest().email().value() + " | " + e.action();
            sent.add(message); System.out.println("[EMAIL] " + message);
        }
        public List<String> sentMessages() { return List.copyOf(sent); }
    }
    public static final class SmsObserver implements BookingObserver {
        private final List<String> sent = new ArrayList<>();
        public void onEvent(BookingEvent e) {
            e.booking().guest().phone().ifPresent(phone -> {
                String message = phone + " | " + e.action(); sent.add(message); System.out.println("[SMS] " + message);
            });
        }
        public List<String> sentMessages() { return List.copyOf(sent); }
    }
    public static final class HousekeepingObserver implements BookingObserver {
        private final HousekeepingRepository tasks;
        public HousekeepingObserver(HousekeepingRepository tasks) { this.tasks = Objects.requireNonNull(tasks); }
        public void onEvent(BookingEvent e) {
            if ("CHECKED_OUT".equals(e.action())) {
                tasks.save(new HousekeepingTask(e.booking().room().number(), e.booking().id()));
                System.out.println("[HOUSEKEEPING] Cleaning task created for room " + e.booking().room().number());
            }
        }
    }
    public static final class AuditObserver implements BookingObserver {
        private final List<String> entries = new ArrayList<>();
        public void onEvent(BookingEvent e) { record("Booking #" + e.booking().id() + " " + e.action() + (e.detail().isBlank() ? "" : " | " + e.detail())); }
        public void record(String message) { entries.add(message); System.out.println("[AUDIT] " + message); }
        public List<String> entries() { return List.copyOf(entries); }
    }
}
