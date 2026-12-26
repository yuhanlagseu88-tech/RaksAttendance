package kr.raks.attendance;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Persistent attendance data. All mutations are saved before rewards are issued. */
public final class AttendanceStore {
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    public record Entry(LocalDate lastDate, int streak, int totalDays, String lastName) {
        public Entry {
            Objects.requireNonNull(lastDate);
            Objects.requireNonNull(lastName);
            if (streak < 1 || totalDays < streak) {
                throw new IllegalArgumentException("잘못된 출석 기록입니다.");
            }
        }
    }

    public record Claim(boolean success, Entry entry) {}

    private final Path file;
    private final Clock clock;
    private Map<UUID, Entry> entries = new LinkedHashMap<>();

    public AttendanceStore(Path file, Clock clock) throws IOException {
        this.file = file;
        this.clock = Objects.requireNonNull(clock);
        if (Files.exists(file)) {
            try {
                entries = parse(Files.readString(file, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                throw new IOException("출석 데이터 파일을 읽을 수 없습니다: " + file, e);
            }
        } else {
            write(entries);
        }
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(ZONE));
    }

    public synchronized Entry get(UUID id) {
        return entries.get(id);
    }

    public synchronized Map<UUID, Entry> snapshot() {
        return new LinkedHashMap<>(entries);
    }

    public synchronized boolean claimedToday(UUID id) {
        Entry e = entries.get(id);
        return e != null && !e.lastDate().isBefore(today());
    }

    public synchronized int currentStreak(UUID id) {
        Entry e = entries.get(id);
        if (e == null) return 0;
        LocalDate today = today();
        if (e.lastDate().equals(today) || e.lastDate().equals(today.minusDays(1))) {
            return e.streak();
        }
        return 0;
    }

    public synchronized Claim claim(UUID id, String name) throws IOException {
        Objects.requireNonNull(id);
        Objects.requireNonNull(name);
        LocalDate today = today();
        Entry old = entries.get(id);
        if (old != null && !old.lastDate().isBefore(today)) {
            return new Claim(false, old);
        }
        int streak = old != null && old.lastDate().equals(today.minusDays(1))
                ? Math.addExact(old.streak(), 1) : 1;
        int total = old == null ? 1 : Math.addExact(old.totalDays(), 1);
        Entry next = new Entry(today, streak, total, name);
        Map<UUID, Entry> copy = new LinkedHashMap<>(entries);
        copy.put(id, next);
        write(copy);
        entries = copy;
        return new Claim(true, next);
    }

    public synchronized boolean reset(UUID id) throws IOException {
        if (!entries.containsKey(id)) return false;
        Map<UUID, Entry> copy = new LinkedHashMap<>(entries);
        copy.remove(id);
        write(copy);
        entries = copy;
        return true;
    }

    public synchronized void updateName(UUID id, String name) throws IOException {
        Entry old = entries.get(id);
        if (old == null || old.lastName().equals(name)) return;
        Map<UUID, Entry> copy = new LinkedHashMap<>(entries);
        copy.put(id, new Entry(old.lastDate(), old.streak(), old.totalDays(), name));
        write(copy);
        entries = copy;
    }

    public synchronized List<UUID> findByName(String name) {
        List<UUID> found = new ArrayList<>();
        for (Map.Entry<UUID, Entry> e : entries.entrySet()) {
            if (e.getValue().lastName().equalsIgnoreCase(name)) found.add(e.getKey());
        }
        return found;
    }

    public synchronized void save() throws IOException {
        write(entries);
    }

    private void write(Map<UUID, Entry> data) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        StringBuilder out = new StringBuilder();
        if (data.isEmpty()) {
            out.append("players: {}\n");
        } else {
            out.append("players:\n");
            for (Map.Entry<UUID, Entry> item : data.entrySet()) {
                Entry e = item.getValue();
                out.append("  ").append(item.getKey()).append(":\n");
                out.append("    lastDate: '").append(e.lastDate()).append("'\n");
                out.append("    streak: ").append(e.streak()).append('\n');
                out.append("    totalDays: ").append(e.totalDays()).append('\n');
                out.append("    lastName: '").append(e.lastName().replace("'", "''")).append("'\n");
            }
        }
        Path temp = Files.createTempFile(parent, "data-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = StandardCharsets.UTF_8.encode(out.toString());
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Map<UUID, Entry> parse(String content) {
        Map<UUID, Entry> result = new LinkedHashMap<>();
        String[] lines = content.replace("\r\n", "\n").split("\n", -1);
        UUID current = null;
        Map<String, String> fields = new LinkedHashMap<>();
        boolean header = false;
        boolean empty = false;
        for (String line : lines) {
            if (line.isBlank()) continue;
            if (!header) {
                if (line.equals("players:")) {
                    header = true;
                    continue;
                }
                if (line.equals("players: {}")) {
                    header = true;
                    empty = true;
                    continue;
                }
                throw new IllegalArgumentException("players 항목이 없습니다.");
            }
            if (empty) throw new IllegalArgumentException("잘못된 데이터 형식입니다.");
            if (line.startsWith("  ") && !line.startsWith("   ") && line.endsWith(":")) {
                if (current != null) result.put(current, toEntry(fields));
                current = UUID.fromString(line.substring(2, line.length() - 1));
                if (result.containsKey(current)) throw new IllegalArgumentException("중복 UUID입니다.");
                fields = new LinkedHashMap<>();
            } else if (line.startsWith("    ") && current != null) {
                int sep = line.indexOf(": ", 4);
                if (sep < 0) throw new IllegalArgumentException("잘못된 데이터 행입니다.");
                String key = line.substring(4, sep);
                String value = line.substring(sep + 2);
                if (!List.of("lastDate", "streak", "totalDays", "lastName").contains(key)
                        || fields.containsKey(key)) {
                    throw new IllegalArgumentException("알 수 없거나 중복된 항목: " + key);
                }
                fields.put(key, value);
            } else {
                throw new IllegalArgumentException("잘못된 데이터 행입니다.");
            }
        }
        if (!header) throw new IllegalArgumentException("비어 있거나 잘못된 데이터 파일입니다.");
        if (current != null) result.put(current, toEntry(fields));
        return result;
    }

    private static Entry toEntry(Map<String, String> f) {
        if (f.size() != 4) throw new IllegalArgumentException("출석 기록 항목이 누락되었습니다.");
        return new Entry(LocalDate.parse(unquote(f.get("lastDate"))),
                Integer.parseInt(f.get("streak")),
                Integer.parseInt(f.get("totalDays")),
                unquote(f.get("lastName")));
    }

    private static String unquote(String s) {
        if (s.length() < 2 || !s.startsWith("'") || !s.endsWith("'")) {
            throw new IllegalArgumentException("잘못된 문자열입니다.");
        }
        return s.substring(1, s.length() - 1).replace("''", "'");
    }
}
