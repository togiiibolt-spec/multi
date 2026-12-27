package mm;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public class MultiMode extends JavaPlugin implements Listener {
    YamlConfiguration data;
    NamespacedKey npcKey, itemKey;
    BedWars bw;
    Survival sv;
    Pvp pvp;
    Board board;
    Gear gear;
    Enchants enchants;
    private final Map<UUID, Consumer<String>> prompts = new ConcurrentHashMap<>();

    @Override public void onEnable() {
        getDataFolder().mkdirs();
        data = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "data.yml"));
        npcKey = new NamespacedKey(this, "npc");
        itemKey = new NamespacedKey(this, "item");
        if (data.getString("bw.world") != null) voidWorld(data.getString("bw.world"));
        if (data.getString("sv.world") != null) new WorldCreator(data.getString("sv.world")).createWorld();
        bw = new BedWars(this);
        sv = new Survival(this);
        pvp = new Pvp(this);
        board = new Board(this);
        gear = new Gear(this);
        Bukkit.getPluginManager().registerEvents(gear, this);
        enchants = new Enchants(this);
        Bukkit.getPluginManager().registerEvents(enchants, this);
        for (Listener l : new Listener[]{this, bw, sv, pvp}) Bukkit.getPluginManager().registerEvents(l, this);
        for (String c : getDescription().getCommands().keySet()) getCommand(c).setExecutor(this);
        for (World w : Bukkit.getWorlds()) new ArrayList<>(w.getEntities()).forEach(this::upgrade);
    }

    @Override public void onDisable() {
        if (pvp != null) pvp.shutdown();
        if (bw != null) bw.shutdown();
        if (data != null) save();
    }

    void save() { saveYaml(data, new File(getDataFolder(), "data.yml")); }

    void saveYaml(YamlConfiguration y, File f) {
        try {
            f.getParentFile().mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) { getLogger().severe("Could not save " + f + ": " + ex.getMessage()); }
    }

    static String color(String s) { return ChatColor.translateAlternateColorCodes('&', s); }
    static void msg(CommandSender s, String m) { s.sendMessage(color("&8[&bMM&8] &7" + m)); }

    static ItemStack item(Material m, String name, String... lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        meta.setDisplayName(color(name));
        List<String> l = new ArrayList<>();
        for (String s : lore) l.add(color(s));
        meta.setLore(l);
        i.setItemMeta(meta);
        return i;
    }

    static void give(Player p, ItemStack i) {
        for (ItemStack left : p.getInventory().addItem(i).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
    }

    static String pretty(Material m) { return m.name().toLowerCase().replace('_', ' '); }

    static String loc(Location l) {
        return l.getWorld().getName() + "," + l.getX() + "," + l.getY() + "," + l.getZ() + "," + l.getYaw() + "," + l.getPitch();
    }

    static Location loc(String s) {
        if (s == null) return null;
        String[] a = s.split(",");
        World w = Bukkit.getWorld(a[0]);
        if (w == null) return null;
        return new Location(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                Float.parseFloat(a[4]), Float.parseFloat(a[5]));
    }

    Location lobby() { return loc(data.getString("lobby")); }
    boolean isLobby(World w) { Location l = lobby(); return l != null && l.getWorld().equals(w); }

    static World voidWorld(String name) {
        return new WorldCreator(name).generator(new ChunkGenerator() {}).createWorld();
    }

    /** Only allow brand new world names so an existing world is never overwritten. */
    boolean badWorldName(Player p, String name) {
        if (!name.matches("[a-z0-9_-]{1,32}") || Bukkit.getWorld(name) != null || new File(Bukkit.getWorldContainer(), name).exists()) {
            msg(p, "&cUse a NEW world name (a-z, 0-9, _ or -).");
            return true;
        }
        return false;
    }

    static void heal(Player p) {
        p.setHealth(20);
        p.setFoodLevel(20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
    }

    // ---------- bots ----------
    String botName(String type) {
        String def = switch (type) {
            case "bwjoin" -> "&c&lBedWars &7(click)";
            case "bwshop" -> "&e&lItem Shop";
            case "svjoin" -> "&a&lSurvival &7(click)";
            case "rtp" -> "&b&lRandom Teleport &7(click)";
            case "eco" -> "&6&lEconomy &7(shop/sell/auction)";
            default -> "&d&lReward Shulker";
        };
        return color(data.getString("names." + type, def));
    }

    /** A bot that looks like a player: a Mannequin on 1.21.9+, otherwise a dressed armor stand. */
    LivingEntity spawnBot(Location at, String type, String skin) {
        String s = data.getString("skins." + type, skin);
        if (!s.matches("[A-Za-z0-9_]{1,16}")) s = "Steve";
        LivingEntity e = null;
        try {
            e = (LivingEntity) at.getWorld().spawnEntity(at, EntityType.valueOf("MANNEQUIN"));
        } catch (IllegalArgumentException ignored) { }
        if (e != null) {
            skin(e, s);
        } else {
            ArmorStand a = at.getWorld().spawn(at, ArmorStand.class);
            a.setArms(true);
            a.setBasePlate(false);
            dress(a, s);
            e = a;
        }
        mark(e, type);
        return e;
    }

    @SuppressWarnings("deprecation")
    private void dress(ArmorStand a, String name) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        org.bukkit.inventory.meta.SkullMeta m = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
        m.setOwningPlayer(Bukkit.getOfflinePlayer(name));
        head.setItemMeta(m);
        EntityEquipment q = a.getEquipment();
        q.setHelmet(head);
        q.setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));
        q.setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));
        q.setBoots(new ItemStack(Material.LEATHER_BOOTS));
    }

    private void skin(LivingEntity e, String name) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "minecraft:data merge entity " + e.getUniqueId()
                + " {profile:\"" + name + "\",immovable:1b,hide_description:1b}");
    }

    void mark(LivingEntity e, String type) {
        try { e.setAI(false); e.setRemoveWhenFarAway(false); } catch (RuntimeException ignored) { }
        e.setSilent(true);
        e.setGravity(false);
        e.setPersistent(true);
        e.setCollidable(false);
        e.setCustomName(botName(type));
        e.setCustomNameVisible(true);
        e.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, type);
    }

    /** Villager bots from older versions become player-style bots. */
    void upgrade(Entity en) {
        String type = botType(en);
        if (type == null || type.equals("shulker")) return;
        en.setCustomName(botName(type));
        if (en instanceof Villager && en.isValid()) {
            Location at = en.getLocation();
            en.remove();
            spawnBot(at, type, "Steve");
        }
    }

    private Entity nearestBot(Player p) {
        return p.getNearbyEntities(4, 4, 4).stream().filter(x -> botType(x) != null)
                .min(Comparator.comparingDouble(x -> x.getLocation().distanceSquared(p.getLocation()))).orElse(null);
    }

    String botType(Entity e) { return e.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING); }

    void rename(String type, String name) {
        if (name.isBlank()) return;
        data.set("names." + type, name);
        save();
        for (World w : Bukkit.getWorlds())
            for (Entity e : w.getEntities()) if (type.equals(botType(e))) e.setCustomName(botName(type));
    }

    @EventHandler public void onLoad(EntitiesLoadEvent e) {
        List<Entity> list = new ArrayList<>(e.getEntities());
        Bukkit.getScheduler().runTask(this, () -> list.forEach(this::upgrade));
    }

    @EventHandler public void botDamage(EntityDamageEvent e) {
        String type = botType(e.getEntity());
        if (type == null) return;
        e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player p
                && p.isSneaking() && p.hasPermission("multimode.admin")) {
            if (type.equals("bwshop")) bw.shop.edit(p);
            if (type.equals("eco")) sv.shop.edit(p);
            if (type.equals("shulker")) sv.crates.edit(p, sv.crates.style(e.getEntity()));
        }
    }

    @EventHandler public void botClick(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof ArmorStand || botType(e.getRightClicked()) == null) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) use(e.getPlayer(), e.getRightClicked());
    }

    // armor stands only report the "interact at" event
    @EventHandler public void standClick(PlayerInteractAtEntityEvent e) {
        if (!(e.getRightClicked() instanceof ArmorStand) || botType(e.getRightClicked()) == null) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) use(e.getPlayer(), e.getRightClicked());
    }

    @EventHandler public void standItems(PlayerArmorStandManipulateEvent e) {
        if (botType(e.getRightClicked()) != null) e.setCancelled(true);
    }

    private void use(Player p, Entity bot) {
        switch (botType(bot)) {
            case "bwjoin" -> bw.join(p);
            case "bwshop" -> bw.openShop(p);
            case "svjoin" -> sv.enter(p);
            case "rtp" -> sv.rtpMenu(p);
            case "eco" -> sv.ecoMenu(p);
            case "shulker" -> sv.crates.use(p, bot);
        }
    }

    void mainMenu(Player p) {
        UUID id = p.getUniqueId();
        new Menu("Game Menu", 5).theme(Material.CYAN_STAINED_GLASS_PANE)
                .set(4, item(Material.NETHER_STAR, "&b&l" + p.getName(), "&7Coins: &6" + sv.money(id),
                        "&7Kills: &a" + pvp.stat(id, "kills"), "&7BedWars wins: &e" + pvp.stat(id, "bwwins")), null)
                .set(20, item(Material.RED_BED, "&c&lBEDWARS", "&7Protect your bed, break theirs", "", "&eClick to join"), e -> { p.closeInventory(); goLobby(p); bw.join(p); })
                .set(22, item(Material.GRASS_BLOCK, "&a&lSURVIVAL", "&7Shop, auctions, crates, RTP", "", "&eClick to travel"), e -> { p.closeInventory(); sv.enter(p); })
                .set(24, item(Material.DIAMOND_SWORD, "&b&lPVP", "&7Duels, free for all, kits", "", "&eClick to travel"), e -> { p.closeInventory(); goLobby(p); })
                .set(40, item(Material.BARRIER, "&cClose"), e -> p.closeInventory())
                .open(p);
    }

    void goLobby(Player p) {
        if (lobby() == null) { msg(p, "&cNo lobby set yet."); return; }
        pvp.forfeit(p);
        bw.leave(p, false);
        p.teleport(lobby());
        pvp.hubItems(p);
    }

    // ---------- menus and chat prompts ----------
    @EventHandler public void menuClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof Menu m) m.click(e);
    }

    @EventHandler public void menuDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    void ask(Player p, String question, Consumer<String> answer) {
        p.closeInventory();
        msg(p, question + " &8(type in chat, or 'cancel')");
        prompts.put(p.getUniqueId(), answer);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST) public void chat(AsyncPlayerChatEvent e) {
        Consumer<String> c = prompts.remove(e.getPlayer().getUniqueId());
        if (c == null) return;
        e.setCancelled(true);
        String text = e.getMessage().trim();
        if (!text.equalsIgnoreCase("cancel")) Bukkit.getScheduler().runTask(this, () -> c.accept(text));
    }

    @EventHandler public void quit(PlayerQuitEvent e) { prompts.remove(e.getPlayer().getUniqueId()); }

    // ---------- commands ----------
    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
        switch (cmd.getName()) {
            case "mm" -> {
                if (!p.hasPermission("multimode.admin")) msg(p, "&cNo permission.");
                else if (a.length == 1 && a[0].equalsIgnoreCase("setlobby")) {
                    String w = p.getWorld().getName();
                    if (w.equals(data.getString("bw.world")) || w.equals(data.getString("sv.world")) || w.equals(data.getString("sv.lobbyworld"))) msg(p, "&cThe lobby needs its own world.");
                    else {
                        data.set("lobby", loc(p.getLocation()));
                        save();
                        pvp.hubItems(p);
                        msg(p, "&aLobby set.");
                    }
                } else if (a.length == 1 && a[0].equalsIgnoreCase("removebot")) {
                    Entity bot = nearestBot(p);
                    if (bot == null) msg(p, "&cNo bot nearby.");
                    else { bot.remove(); msg(p, "Bot removed."); }
                } else if (a.length == 2 && a[0].equalsIgnoreCase("skin") && a[1].matches("[A-Za-z0-9_]{1,16}")) {
                    Entity bot = nearestBot(p);
                    if (bot == null || bot instanceof Shulker) { msg(p, "&cStand next to a bot."); break; }
                    data.set("skins." + botType(bot), a[1]);
                    save();
                    if (bot instanceof ArmorStand stand) dress(stand, a[1]); else skin((LivingEntity) bot, a[1]);
                    msg(p, "Skin changed.");
                } else if (a.length >= 2 && a[0].equalsIgnoreCase("title")) {
                    data.set("board.title", String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
                    save();
                    msg(p, "Scoreboard title saved.");
                } else msg(p, "/mm setlobby | removebot | skin <playername> | title <text>");
            }
            case "bw" -> bw.command(p, a);
            case "lobby" -> goLobby(p);
            case "menu" -> mainMenu(p);
            case "board" -> board.toggle(p);
            case "gear" -> gear.command(p, a);
            case "ce" -> enchants.command(p, a);
            case "crate" -> sv.crates.command(p, "crate", a);
            default -> sv.command(p, cmd.getName(), a);
        }
        return true;
    }
}
