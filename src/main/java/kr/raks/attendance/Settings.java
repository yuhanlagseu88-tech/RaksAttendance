package kr.raks.attendance;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class Settings {
    final List<String> daily;
    final String dailyDescription;
    final Map<Integer, List<String>> milestones;
    final Map<Integer, String> descriptions;
    final Map<String, String> messages;
    final String title;
    final boolean sound;

    private Settings(YamlConfiguration y) {
        ConfigurationSection rewards = y.getConfigurationSection("rewards");
        if (rewards == null) throw new IllegalArgumentException("rewards 항목이 없습니다.");
        daily = commands(rewards, "daily", "rewards.daily");
        dailyDescription = y.getString("descriptions.daily", "기본 출석 보상");

        Map<Integer, List<String>> m = new TreeMap<>();
        Map<Integer, String> d = new TreeMap<>();
        Object raw = rewards.get("milestones");
        if (raw != null) {
            ConfigurationSection section = rewards.getConfigurationSection("milestones");
            if (section == null) throw new IllegalArgumentException("rewards.milestones는 목록 묶음이어야 합니다.");
            for (String key : section.getKeys(false)) {
                int day;
                try {
                    day = Integer.parseInt(key);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("연속 출석일은 숫자여야 합니다: " + key);
                }
                if (day < 1 || !Integer.toString(day).equals(key)) {
                    throw new IllegalArgumentException("잘못된 연속 출석일: " + key);
                }
                m.put(day, commands(section, key, "rewards.milestones." + key));
            }
        }
        milestones = Collections.unmodifiableMap(m);
        for (int day : new int[]{3, 7, 14, 30}) {
            d.put(day, y.getString("descriptions.milestones." + day, ""));
        }
        descriptions = Collections.unmodifiableMap(d);

        Map<String, String> msg = new LinkedHashMap<>();
        msg.put("prefix", y.getString("messages.prefix", "&a[출석체크] &r"));
        msg.put("success", y.getString("messages.success", "&e%player%님, 출석이 완료되었습니다! &7(연속 %streak%일 / 누적 %total%일)"));
        msg.put("already", y.getString("messages.already", "&c오늘은 이미 출석했습니다. 한국 시간 자정 이후에 다시 받을 수 있습니다."));
        msg.put("milestone", y.getString("messages.milestone", "&6연속 %streak%일 출석 보너스를 받았습니다!"));
        msg.put("error", y.getString("messages.error", "&c출석 처리 중 오류가 발생했습니다. 관리자에게 문의해 주세요."));
        messages = Collections.unmodifiableMap(msg);
        title = y.getString("gui.title", "&8출석체크 &7| &a매일 자정(KST) 초기화");
        sound = y.getBoolean("sound", true);
    }

    static Settings load(Path path) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            y.load(reader);
        }
        return new Settings(y);
    }

    private static List<String> commands(ConfigurationSection section, String key, String path) {
        Object value = section.get(key);
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException(path + "는 명령어 리스트여야 합니다.");
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String s) || s.isBlank() || s.contains("\n") || s.contains("\r")) {
                throw new IllegalArgumentException(path + "에 잘못된 명령어가 있습니다.");
            }
            String command = s.trim();
            if (command.startsWith("/")) command = command.substring(1).trim();
            if (command.isEmpty()) throw new IllegalArgumentException(path + "에 빈 명령어가 있습니다.");
            result.add(command);
        }
        return List.copyOf(result);
    }
}
