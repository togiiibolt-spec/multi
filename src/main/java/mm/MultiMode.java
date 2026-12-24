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
        for (Listener l : new Listener[]{this, bw, sv, pvp}) Bukkit.getPluginManager().registerEvents(l, this);
        for (String c : getDescription().getCommands().keySet()) getCommand(c).setExecutor(this);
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
            case "eco" -> "&6&lEconomy &7(shop/sell/auction)";
            default -> "&d&lReward Shulker";
        };
        return color(data.getString("names." + type, def));
    }

    <T extends LivingEntity> T spawnBot(Class<T> kind, Location at, String type) {
        T e = at.getWorld().spawn(at, kind);
        e.setAI(false);
        e.setSilent(true);
        e.setGravity(false);
        e.setPersistent(true);
        e.setRemoveWhenFarAway(false);
        e.setCollidable(false);
        e.setCustomName(botName(type));
        e.setCustomNameVisible(true);
        e.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, type);
        return e;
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
        for (Entity en : e.getEntities()) if (botType(en) != null) en.setCustomName(botName(botType(en)));
    }

    @EventHandler public void botDamage(EntityDamageEvent e) {
        String type = botType(e.getEntity());
        if (type == null) return;
        e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player p
                && p.isSneaking() && p.hasPermission("multimode.admin")) {
            if (type.equals("bwshop")) bw.shop.edit(p);
            if (type.equals("eco")) sv.shop.edit(p);
            if (type.equals("shulker")) sv.editCrate(p);
        }
    }

    @EventHandler public void botClick(PlayerInteractEntityEvent e) {
        String type = botType(e.getRightClicked());
        if (type == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        switch (type) {
            case "bwjoin" -> bw.join(p);
            case "bwshop" -> bw.openShop(p);
            case "svjoin" -> sv.enter(p);
            case "eco" -> sv.ecoMenu(p);
            case "shulker" -> sv.openCrate(p);
        }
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
                    if (w.equals(data.getString("bw.world")) || w.equals(data.getString("sv.world"))) msg(p, "&cThe lobby needs its own world.");
                    else {
                        data.set("lobby", loc(p.getLocation()));
                        save();
                        pvp.hubItems(p);
                        msg(p, "&aLobby set.");
                    }
                } else if (a.length == 1 && a[0].equalsIgnoreCase("removebot")) {
                    p.getNearbyEntities(4, 4, 4).stream().filter(x -> botType(x) != null)
                            .min(Comparator.comparingDouble(x -> x.getLocation().distanceSquared(p.getLocation())))
                            .ifPresentOrElse(x -> { x.remove(); msg(p, "Bot removed."); }, () -> msg(p, "&cNo bot nearby."));
                } else msg(p, "/mm setlobby | /mm removebot");
            }
            case "bw" -> bw.command(p, a);
            case "lobby" -> {
                if (lobby() == null) { msg(p, "&cNo lobby set yet."); break; }
                pvp.forfeit(p);
                bw.leave(p, false);
                p.teleport(lobby());
                pvp.hubItems(p);
            }
            default -> sv.command(p, cmd.getName(), a);
        }
        return true;
    }
}
