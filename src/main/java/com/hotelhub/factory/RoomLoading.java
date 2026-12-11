package com.hotelhub.factory;

import com.hotelhub.domain.Domain.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Factory Method room creation and a loader independent of concrete room types. */
public final class RoomLoading {
    private RoomLoading() {}
    public interface RoomFactory { Room create(int number, RoomStatus status); }
    public static final class SingleRoomFactory implements RoomFactory { public Room create(int n, RoomStatus s) { return new SingleRoom(n, s); } }
    public static final class DoubleRoomFactory implements RoomFactory { public Room create(int n, RoomStatus s) { return new DoubleRoom(n, s); } }
    public static final class SuiteRoomFactory implements RoomFactory { public Room create(int n, RoomStatus s) { return new SuiteRoom(n, s); } }

    public static final class RoomLoader {
        private final Map<String, RoomFactory> factories;
        public RoomLoader(Map<String, RoomFactory> factories) {
            Map<String, RoomFactory> normalized = new HashMap<>();
            factories.forEach((k, v) -> normalized.put(k.trim().toUpperCase(Locale.ROOT), Objects.requireNonNull(v)));
            this.factories = Map.copyOf(normalized);
        }
        public List<Room> load(Path source) throws IOException {
            List<Room> rooms = new ArrayList<>();
            Set<Integer> numbers = new HashSet<>();
            int lineNumber = 0;
            for (String raw : Files.readAllLines(source)) {
                lineNumber++;
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] fields = line.split(";", -1);
                if (fields.length < 2 || fields.length > 3)
                    throw new IllegalArgumentException("Invalid rooms.txt line " + lineNumber + ": " + raw);
                String type = fields[0].trim().toUpperCase(Locale.ROOT);
                RoomFactory factory = factories.get(type);
                if (factory == null) throw new IllegalArgumentException("No room factory registered for type " + type);
                int number = Integer.parseInt(fields[1].trim());
                if (!numbers.add(number)) throw new IllegalArgumentException("Duplicate room number " + number);
                RoomStatus status = fields.length == 3 && !fields[2].isBlank()
                        ? RoomStatus.valueOf(fields[2].trim().toUpperCase(Locale.ROOT)) : RoomStatus.AVAILABLE;
                rooms.add(factory.create(number, status));
            }
            return List.copyOf(rooms);
        }
    }
}
