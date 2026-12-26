package kr.raks.attendance;

import java.io.File;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

public final class RaksAttendance extends JavaPlugin implements Listener, TabExecutor {
    private static final String DISCORD = "https://discord.gg/YkevSde8hg";
    private static final int CLAIM_SLOT = 13;
    private static final int CREDIT_SLOT = 22;
    private static final int CLOSE_SLOT = 26;
    private static final int[] MILESTONE_DAYS = {3, 7, 14, 30};
    private static final int[] MILESTONE_SLOTS = {10, 11, 15, 16};

    private AttendanceStore store;
    private Settings settings;
    private final Set<Menu> menus = new HashSet<>();

    private final class Menu implements InventoryHolder {
        final UUID owner;
        final Inventory inventory;

        Menu(UUID owner) {
            this.owner = owner;
            this.inventory = Bukkit.createInventory(this, 27, color(settings.title));
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public void onEnable() {
        try {
            saveDefaultConfig();
            settings = Settings.load(new File(getDataFolder(), "config.yml").toPath());
            store = new AttendanceStore(new File(getDataFolder(), "data.yml").toPath(), Clock.systemUTC());
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "설정 또는 출석 데이터를 불러오지 못해 플러그인을 비활성화합니다. 기존 데이터는 덮어쓰지 않습니다.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        for (String name : List.of("출석", "출석관리")) {
            PluginCommand command = Objects.requireNonNull(getCommand(name), name);
            command.setExecutor(this);
            command.setTabCompleter(this);
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::refreshMenus, 200L, 200L);
        getLogger().info("RaksAttendance 1.0.0 활성화 완료 (Asia/Seoul).");
    }

    @Override
    public void onDisable() {
        closeMenus();
        if (store != null) {
            try {
                store.save();
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "출석 데이터 저장 실패", e);
            }
        }
    }

    private Menu menuOf(Inventory inventory) {
        if (inventory == null) return null;
        InventoryHolder holder = inventory.getHolder();
        return holder instanceof Menu menu ? menu : null;
    }

    private void open(Player player) {
        Menu menu = new Menu(player.getUniqueId());
        render(menu, player);
        player.openInventory(menu.inventory);
        menus.add(menu);
    }

    private void closeMenus() {
        for (Menu menu : new ArrayList<>(menus)) {
            for (HumanEntity viewer : new ArrayList<>(menu.inventory.getViewers())) {
                viewer.closeInventory();
            }
        }
        menus.clear();
    }

    private void refreshMenus() {
        if (store == null || settings == null) return;
        for (Menu menu : new ArrayList<>(menus)) {
            Player player = Bukkit.getPlayer(menu.owner);
            if (player != null && player.isOnline()) render(menu, player);
        }
    }

    private void render(Menu menu, Player player) {
        Inventory inv = menu.inventory;
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        UUID id = player.getUniqueId();
        AttendanceStore.Entry entry = store.get(id);
        LocalDate today = store.today();
        boolean claimed = store.claimedToday(id);
        int streak = store.currentStreak(id);
        int total = entry == null ? 0 : entry.totalDays();

        inv.setItem(2, item(Material.BOOK, "&b누적 출석일",
                "&f누적 출석: &b" + total + "일",
                "&7마지막 출석: &f" + (entry == null ? "기록 없음" : entry.lastDate().toString())));
        inv.setItem(4, item(Material.CLOCK, "&e오늘 날짜 (KST)",
                "&f" + today,
                "&7매일 한국 시간 00:00에 초기화됩니다."));
        inv.setItem(6, item(Material.BLAZE_POWDER, "&6현재 연속 출석",
                "&f연속 출석: &6" + streak + "일",
                "&7하루라도 빠지면 1일부터 다시 시작합니다."));

        List<String> dailyLore = new ArrayList<>();
        dailyLore.add("&7기본 보상: &f" + settings.dailyDescription);
        if (claimed) {
            dailyLore.add("");
            dailyLore.add("&7오늘의 보상을 이미 받았습니다.");
            dailyLore.add("&7내일 다시 출석해 주세요!");
            inv.setItem(CLAIM_SLOT, item(Material.BARRIER, "&c오늘 출석 완료", dailyLore.toArray(new String[0])));
        } else {
            int next = streak + 1;
            dailyLore.add("&7오늘 출석하면 연속 &6" + next + "일");
            if (settings.milestones.containsKey(next)) {
                dailyLore.add("&6연속 출석 보너스도 함께 지급됩니다!");
            }
            dailyLore.add("");
            dailyLore.add("&a클릭하여 출석하고 보상을 받으세요.");
            inv.setItem(CLAIM_SLOT, item(Material.EMERALD, "&a오늘 출석하기", dailyLore.toArray(new String[0])));
        }

        for (int i = 0; i < MILESTONE_DAYS.length; i++) {
            int day = MILESTONE_DAYS[i];
            boolean achieved = streak >= day;
            List<String> commands = settings.milestones.getOrDefault(day, List.of());
            List<String> lore = new ArrayList<>();
            String description = settings.descriptions.getOrDefault(day, "");
            if (commands.isEmpty()) {
                lore.add("&7설정된 보너스 보상이 없습니다.");
            } else if (!description.isBlank()) {
                lore.add("&7보너스: &f" + description);
            } else {
                lore.add("&7보너스 보상 " + commands.size() + "종이 지급됩니다.");
            }
            lore.add("");
            if (achieved) {
                lore.add("&a✔ 달성 완료");
            } else {
                lore.add("&7아직 달성하지 못했습니다.");
                lore.add("&e" + (day - streak) + "일 더 연속 출석하면 달성합니다.");
            }
            lore.add("&8연속 " + day + "일째 출석할 때 기본 보상과 함께 지급");
            inv.setItem(MILESTONE_SLOTS[i], item(
                    achieved ? Material.LIME_WOOL : Material.CHEST,
                    (achieved ? "&a" : "&e") + "연속 " + day + "일 보너스",
                    lore.toArray(new String[0])));
        }

        inv.setItem(CREDIT_SLOT, item(Material.NAME_TAG, "&d락스 봇 제작소",
                "&7RaksAttendance v1.0.0",
                "&7외주·커스텀 문의: &f" + DISCORD,
                "&e클릭하면 채팅으로 문의 링크를 보냅니다."));
        inv.setItem(CLOSE_SLOT, item(Material.OAK_DOOR, "&f닫기"));
    }

    @SuppressWarnings("deprecation")
    private static ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(name));
            List<String> lines = new ArrayList<>();
            for (String line : lore) lines.add(color(line));
            meta.setLore(lines);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    // InventoryEvent#getInventory returns the top inventory on both 1.20 and 1.21.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Menu menu = menuOf(event.getInventory());
        if (menu == null) return;
        boolean previouslyCancelled = event.isCancelled();
        event.setCancelled(true);
        if (previouslyCancelled) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!player.getUniqueId().equals(menu.owner)) return;
        if (event.getClickedInventory() == null || menuOf(event.getClickedInventory()) != menu) return;
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT) return;

        int slot = event.getRawSlot();
        if (slot == CLAIM_SLOT) {
            claim(player);
            render(menu, player);
        } else if (slot == CREDIT_SLOT) {
            send(player, "&7외주·커스텀 문의: &f" + DISCORD);
            TextComponent link = new TextComponent(color("&b[디스코드 서버 열기]"));
            link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, DISCORD));
            player.spigot().sendMessage(link);
        } else if (slot == CLOSE_SLOT) {
            getServer().getScheduler().runTask(this, () -> {
                if (player.isOnline() && menu.inventory.getViewers().contains(player)) {
                    player.closeInventory();
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (menuOf(event.getInventory()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void protectClick(InventoryClickEvent event) {
        if (menuOf(event.getInventory()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void protectDrag(InventoryDragEvent event) {
        if (menuOf(event.getInventory()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMove(InventoryMoveItemEvent event) {
        if (menuOf(event.getSource()) != null || menuOf(event.getDestination()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Menu menu = menuOf(event.getInventory());
        if (menu != null) menus.remove(menu);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        try {
            store.updateName(player.getUniqueId(), player.getName());
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "플레이어 닉네임 갱신 실패: " + player.getUniqueId(), e);
        }
    }

    private void claim(Player player) {
        if (!player.hasPermission("raksattendance.use")) {
            send(player, "&c출석체크를 사용할 권한이 없습니다.");
            return;
        }
        String name = player.getName();
        if (name.isBlank() || name.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            getLogger().warning("보상 명령어에 사용할 수 없는 플레이어 이름: " + player.getUniqueId());
            send(player, settings.messages.get("error"));
            return;
        }

        AttendanceStore.Claim result;
        try {
            result = store.claim(player.getUniqueId(), name);
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "출석 저장 실패, 보상을 지급하지 않았습니다: " + player.getUniqueId(), e);
            send(player, settings.messages.get("error"));
            return;
        }
        AttendanceStore.Entry entry = result.entry();
        if (!result.success()) {
            send(player, format(settings.messages.get("already"), player, entry));
            return;
        }

        Settings active = settings;
        boolean ok = dispatch(active.daily, player, entry);
        List<String> bonus = active.milestones.getOrDefault(entry.streak(), List.of());
        boolean bonusOk = true;
        if (!bonus.isEmpty()) bonusOk = dispatch(bonus, player, entry);

        send(player, format(active.messages.get("success"), player, entry));
        if (!bonus.isEmpty() && bonusOk) {
            send(player, format(active.messages.get("milestone"), player, entry));
        }
        if (!ok || !bonusOk) {
            send(player, "&c일부 보상을 지급하지 못했습니다. 관리자에게 문의해 주세요.");
        }
        if (active.sound) {
            // Same sound as Sound.ENTITY_PLAYER_LEVELUP; string form works across 1.20.x and 1.21.x.
            player.playSound(player.getLocation(), "minecraft:entity.player.levelup", 1.0f, 1.0f);
        }
    }

    private boolean dispatch(List<String> commands, Player player, AttendanceStore.Entry entry) {
        boolean ok = true;
        for (String template : commands) {
            String command = format(template, player, entry);
            try {
                if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                    ok = false;
                    getLogger().warning("보상 명령어 실행 실패: " + command);
                }
            } catch (RuntimeException e) {
                ok = false;
                getLogger().log(Level.WARNING, "보상 명령어 실행 중 오류: " + command, e);
            }
        }
        return ok;
    }

    private static String format(String text, Player player, AttendanceStore.Entry e) {
        return text.replace("%player%", player.getName())
                .replace("%uuid%", player.getUniqueId().toString())
                .replace("%streak%", Integer.toString(e.streak()))
                .replace("%total%", Integer.toString(e.totalDays()))
                .replace("%date%", e.lastDate().toString());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("출석")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("이 명령어는 게임 내 플레이어만 사용할 수 있습니다.");
                return true;
            }
            if (!player.hasPermission("raksattendance.use")) {
                send(player, "&c출석체크를 사용할 권한이 없습니다.");
                return true;
            }
            open(player);
            return true;
        }

        if (!sender.hasPermission("raksattendance.admin")) {
            send(sender, "&c관리자 권한이 없습니다.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            File config = new File(getDataFolder(), "config.yml");
            try {
                Settings loaded = Settings.load(config.toPath());
                closeMenus();
                settings = loaded;
                send(sender, "&aconfig.yml을 다시 불러왔습니다.");
            } catch (Exception e) {
                getLogger().log(Level.WARNING, "설정 다시 불러오기 실패", e);
                send(sender, "&c설정을 불러오지 못했습니다. 기존 설정을 유지합니다: " + e.getMessage());
            }
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            reset(sender, args[1]);
            return true;
        }
        send(sender, "&e사용법: /출석관리 reload &7또는 &e/출석관리 reset <닉네임>");
        return true;
    }

    private void reset(CommandSender sender, String target) {
        UUID id = null;
        try {
            UUID parsed = UUID.fromString(target);
            if (store.get(parsed) != null) id = parsed;
        } catch (IllegalArgumentException ignored) {
            // Not a UUID; look up by nickname.
        }
        if (id == null) {
            Player online = Bukkit.getPlayerExact(target);
            if (online != null && store.get(online.getUniqueId()) != null) {
                id = online.getUniqueId();
            } else {
                List<UUID> matches = store.findByName(target);
                if (matches.size() > 1) {
                    send(sender, "&c같은 닉네임의 기록이 여러 개 있습니다. UUID로 초기화해 주세요:");
                    for (UUID match : matches) sender.sendMessage(match.toString());
                    return;
                }
                if (matches.size() == 1) id = matches.get(0);
            }
        }
        if (id == null) {
            send(sender, "&c" + target + "님의 출석 기록을 찾을 수 없습니다.");
            return;
        }
        String name = store.get(id).lastName();
        try {
            store.reset(id);
            refreshMenus();
            send(sender, "&a" + name + "님의 출석 기록을 초기화했습니다. 오늘 출석을 다시 할 수 있습니다.");
            Player online = Bukkit.getPlayer(id);
            if (online != null) send(online, "&e관리자가 출석 기록을 초기화했습니다.");
            getLogger().info(sender.getName() + " 님이 " + name + " (" + id + ") 출석 기록을 초기화했습니다.");
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "출석 초기화 저장 실패", e);
            send(sender, settings.messages.get("error"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equals("출석관리") || !sender.hasPermission("raksattendance.admin")) {
            return Collections.emptyList();
        }
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.add("reload");
            options.add("reset");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            for (AttendanceStore.Entry e : store.snapshot().values()) options.add(e.lastName());
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(prefix));
        Collections.sort(options);
        return options;
    }

    private void send(CommandSender sender, String message) {
        sender.sendMessage(color(settings.messages.get("prefix") + message));
    }

    @SuppressWarnings("deprecation")
    private static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }
}
