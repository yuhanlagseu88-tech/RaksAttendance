package kr.raks.attendance;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AttendanceStoreTest {
    @TempDir Path dir;
    private MutableClock clock;
    private Path file;
    private AttendanceStore store;
    private final UUID player = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-26T03:00:00Z");
        private final ZoneId zone;
        MutableClock() { this(ZoneOffset.UTC); }
        private MutableClock(ZoneId zone) { this.zone = zone; }
        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId z) {
            MutableClock outer = this;
            return new Clock() {
                @Override public ZoneId getZone() { return z; }
                @Override public Clock withZone(ZoneId next) { return outer.withZone(next); }
                @Override public Instant instant() { return outer.now; }
            };
        }
        @Override public Instant instant() { return now; }
        void set(String instant) { now = Instant.parse(instant); }
        void days(int n) { now = now.plusSeconds(86400L * n); }
    }

    @BeforeEach void setup() throws Exception {
        clock = new MutableClock();
        file = dir.resolve("RaksAttendance").resolve("data.yml");
        store = new AttendanceStore(file, clock);
    }

    @Test void firstClaim() throws Exception {
        var c = store.claim(player, "Steve");
        assertTrue(c.success());
        assertEquals(1, c.entry().streak());
        assertEquals(1, c.entry().totalDays());
        assertEquals(LocalDate.of(2026, 12, 26), c.entry().lastDate());
        assertTrue(store.claimedToday(player));
    }

    @Test void duplicateSameDayRejected() throws Exception {
        assertTrue(store.claim(player, "Steve").success());
        assertFalse(store.claim(player, "Steve").success());
        clock.set("2026-12-26T14:59:59Z");
        assertFalse(store.claim(player, "Steve").success());
        assertEquals(1, store.get(player).totalDays());
    }

    @Test void dayChangesAtKoreanMidnight() throws Exception {
        clock.set("2026-12-26T14:59:59Z"); // 23:59:59 KST
        assertEquals(LocalDate.of(2026, 12, 26), store.today());
        assertTrue(store.claim(player, "Steve").success());
        clock.set("2026-12-26T15:00:00Z"); // 00:00 KST next day, still same UTC day
        assertEquals(LocalDate.of(2026, 12, 27), store.today());
        assertFalse(store.claimedToday(player));
        var c = store.claim(player, "Steve");
        assertTrue(c.success());
        assertEquals(2, c.entry().streak());
        clock.set("2026-12-27T00:00:00Z"); // UTC midnight does not reset Korean day
        assertFalse(store.claim(player, "Steve").success());
    }

    @Test void consecutiveDaysReachThirty() throws Exception {
        for (int day = 1; day <= 30; day++) {
            var c = store.claim(player, "Steve");
            assertTrue(c.success());
            assertEquals(day, c.entry().streak());
            assertEquals(day, c.entry().totalDays());
            clock.days(1);
        }
    }

    @Test void missedDayResetsStreakButKeepsTotal() throws Exception {
        store.claim(player, "Steve");
        clock.days(1);
        store.claim(player, "Steve");
        clock.days(1);
        assertEquals(2, store.currentStreak(player));
        clock.days(1);
        assertEquals(0, store.currentStreak(player));
        var c = store.claim(player, "Steve");
        assertTrue(c.success());
        assertEquals(1, c.entry().streak());
        assertEquals(3, c.entry().totalDays());
        clock.days(10);
        assertEquals(1, store.claim(player, "Steve").entry().streak());
        assertEquals(4, store.get(player).totalDays());
    }

    @Test void persistsAcrossRestart() throws Exception {
        store.claim(player, "Steve");
        clock.days(1);
        store.claim(player, "Steve");
        AttendanceStore reloaded = new AttendanceStore(file, clock);
        assertEquals(store.get(player), reloaded.get(player));
        assertFalse(reloaded.claim(player, "Steve").success());

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        String p = "players." + player;
        assertEquals("2026-12-27", yaml.getString(p + ".lastDate"));
        assertEquals(2, yaml.getInt(p + ".streak"));
        assertEquals(2, yaml.getInt(p + ".totalDays"));
        assertEquals("Steve", yaml.getString(p + ".lastName"));
    }

    @Test void playersAreIndependentAndRenameKeepsUuid() throws Exception {
        UUID other = UUID.randomUUID();
        store.claim(player, "Steve");
        assertTrue(store.claim(other, "Alex").success());
        store.updateName(player, "NewSteve");
        AttendanceStore reloaded = new AttendanceStore(file, clock);
        assertEquals(List.of(player), reloaded.findByName("newsteve"));
        assertTrue(reloaded.findByName("Steve").isEmpty());
        assertEquals(1, reloaded.get(other).totalDays());
        assertFalse(reloaded.claim(player, "NewSteve").success());
    }

    @Test void resetRemovesOnlySelectedPlayer() throws Exception {
        UUID other = UUID.randomUUID();
        store.claim(player, "Steve");
        store.claim(other, "Alex");
        assertTrue(store.reset(player));
        assertFalse(store.reset(player));
        AttendanceStore reloaded = new AttendanceStore(file, clock);
        assertNull(reloaded.get(player));
        assertNotNull(reloaded.get(other));
        assertTrue(reloaded.claim(player, "Steve").success());
        assertTrue(reloaded.reset(player));
        assertTrue(reloaded.reset(other));
        assertTrue(new AttendanceStore(file, clock).snapshot().isEmpty());
    }

    @Test void clockMovingBackwardDoesNotGrantAnotherReward() throws Exception {
        store.claim(player, "Steve");
        clock.days(-1);
        assertFalse(store.claim(player, "Steve").success());
        assertEquals(1, store.get(player).totalDays());
    }

    @Test void yearAndLeapDayBoundaries() throws Exception {
        clock.set("2027-12-31T03:00:00Z");
        store.claim(player, "Steve");
        clock.days(1);
        assertEquals(2, store.claim(player, "Steve").entry().streak());

        UUID other = UUID.randomUUID();
        clock.set("2028-02-28T03:00:00Z");
        store.claim(other, "Alex");
        clock.days(1);
        assertEquals(LocalDate.of(2028, 2, 29), store.today());
        assertEquals(2, store.claim(other, "Alex").entry().streak());
        clock.days(1);
        assertEquals(3, store.claim(other, "Alex").entry().streak());
    }

    @Test void corruptDataIsNotOverwritten() throws Exception {
        Files.writeString(file, "this is broken");
        assertThrows(IOException.class, () -> new AttendanceStore(file, clock));
        assertEquals("this is broken", Files.readString(file));
    }

    @Test void failedSaveDoesNotRecordClaim() throws Exception {
        Files.delete(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("blocker"), "x");
        assertThrows(IOException.class, () -> store.claim(player, "Steve"));
        assertNull(store.get(player));
    }

    @Test void concurrentClaimsOnlyOneSucceeds() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> jobs = new ArrayList<>();
            for (int i = 0; i < 16; i++) jobs.add(() -> store.claim(player, "Steve").success());
            int successes = 0;
            for (Future<Boolean> f : pool.invokeAll(jobs)) if (f.get()) successes++;
            assertEquals(1, successes);
            assertEquals(1, store.get(player).totalDays());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void bundledConfigLoads() throws Exception {
        Path config = dir.resolve("config.yml");
        try (var in = getClass().getResourceAsStream("/config.yml")) {
            assertNotNull(in);
            Files.copy(in, config);
        }
        Settings s = Settings.load(config);
        assertEquals(2, s.daily.size());
        assertEquals(List.of(3, 7, 14, 30), new ArrayList<>(s.milestones.keySet()));
        assertTrue(s.daily.get(0).contains("%player%"));

        Files.writeString(config, "rewards:\n  daily: invalid\n");
        assertThrows(IllegalArgumentException.class, () -> Settings.load(config));
    }
}
