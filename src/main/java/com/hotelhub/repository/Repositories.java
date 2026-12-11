package com.hotelhub.repository;

import com.hotelhub.domain.Domain.*;
import java.util.*;

/** Repository interfaces and in-memory implementations (no database required). */
public final class Repositories {
    private Repositories() {}
    public interface BookingRepository {
        void save(Booking booking);
        Optional<Booking> find(long id);
        List<Booking> all();
        void remove(long id);
    }
    public static final class InMemoryBookingRepository implements BookingRepository {
        private final Map<Long, Booking> data = new LinkedHashMap<>();
        public void save(Booking booking) { data.put(booking.id(), booking); }
        public Optional<Booking> find(long id) { return Optional.ofNullable(data.get(id)); }
        public List<Booking> all() { return List.copyOf(data.values()); }
        public void remove(long id) { data.remove(id); }
    }
    public interface RoomRepository {
        List<Room> all();
        Optional<Room> byNumber(int roomNumber);
    }
    public static final class InMemoryRoomRepository implements RoomRepository {
        private final Map<Integer, Room> rooms = new LinkedHashMap<>();
        public InMemoryRoomRepository(Collection<Room> rooms) {
            for (Room room : rooms) {
                if (this.rooms.putIfAbsent(room.number(), room) != null)
                    throw new IllegalArgumentException("Duplicate room number " + room.number());
            }
        }
        public List<Room> all() { return List.copyOf(rooms.values()); }
        public Optional<Room> byNumber(int roomNumber) { return Optional.ofNullable(rooms.get(roomNumber)); }
    }
    public enum TaskStatus { PENDING, COMPLETED }
    public static final class HousekeepingTask {
        private final int roomNumber;
        private final long bookingId;
        private TaskStatus status = TaskStatus.PENDING;
        public HousekeepingTask(int roomNumber, long bookingId) { this.roomNumber = roomNumber; this.bookingId = bookingId; }
        public int roomNumber() { return roomNumber; }
        public long bookingId() { return bookingId; }
        public TaskStatus status() { return status; }
        public void complete() { status = TaskStatus.COMPLETED; }
        @Override public String toString() { return "Room " + roomNumber + " | Booking #" + bookingId + " | " + status; }
    }
    public interface HousekeepingRepository {
        void save(HousekeepingTask task);
        Optional<HousekeepingTask> pendingForRoom(int roomNumber);
        List<HousekeepingTask> all();
        void removeForBooking(long bookingId);
    }
    public static final class InMemoryHousekeepingRepository implements HousekeepingRepository {
        private final List<HousekeepingTask> tasks = new ArrayList<>();
        public void save(HousekeepingTask task) { tasks.add(task); }
        public Optional<HousekeepingTask> pendingForRoom(int roomNumber) {
            return tasks.stream().filter(t -> t.roomNumber() == roomNumber && t.status() == TaskStatus.PENDING).findFirst();
        }
        public List<HousekeepingTask> all() { return List.copyOf(tasks); }
        public void removeForBooking(long bookingId) { tasks.removeIf(t -> t.bookingId() == bookingId && t.status() == TaskStatus.PENDING); }
    }
}
