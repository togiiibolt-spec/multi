package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** Any number of named, coloured reward shulkers, opened with their own keys. */
public class Crates implements Listener {
    private static final DyeColor[] COLORS = {DyeColor.RED, DyeColor.LIGHT_BLUE, DyeColor.PURPLE, DyeColor.LIME, DyeColor.ORANGE,
            DyeColor.YELLOW, DyeColor.PINK, DyeColor.CYAN, DyeColor.BLUE, DyeColor.MAGENTA, DyeColor.GREEN, DyeColor.WHITE,
            DyeColor.BROWN, DyeColor.BLACK, DyeColor.GRAY, DyeColor.LIGHT_GRAY};
    private static final String[] CODES = {"&c", "&b", "&5", "&a", "&6", "&e", "&d", "&3", "&9", "&d", "&2", "&f", "&6", "&8", "&8", "&7"};
    private static final String[] EFFECTS = {"fire", "ice", "void", "star", "heart", "nature"};
    private static final Particle[] PARTICLES = {Particle.FLAME, Particle.SNOWFLAKE, Particle.PORTAL, Particle.END_ROD, Particle.HEART, Particle.COMPOSTER};

    private final MultiMode mm;
    private final Survival sv;
    private final NamespacedKey keyTag;
    private final Set<UUID> opening = new HashSet<>(), busy = new HashSet<>();
    private final Set<Item> displays = new HashSet<>();
    private int tick;

    Crates(MultiMode mm, Survival sv) {
        this.mm = mm;
        this.sv = sv;
        keyTag = new NamespacedKey(mm, "key");
        if (!mm.data.contains("crates")) {
            for (String id : new String[]{"fire", "ice", "void"}) {
                make(id, "&l" + id.toUpperCase() + " CRATE", id);
                mm.data.set("crates." + id + ".items", mm.data.getList("sv.crate." + id, mm.data.getList("sv.crate.items", new ArrayList<>())));
            }
            mm.save();
        }
        Bukkit.getPluginManager().registerEvents(this, mm);
        Bukkit.getScheduler().runTaskTimer(mm, this::idle, 20, 5);
    }

    // ---------- crate types ----------
    List<String> ids() {
        var s = mm.data.getConfigurationSection("crates");
        return s == null ? new ArrayList<>() : new ArrayList<>(s.getKeys(false));
    }

    boolean exists(String id) { return ids().contains(id); }

    private void make(String id, String name, String effect) {
        Set<Integer> used = new HashSet<>();
        for (String other : ids()) used.add(mm.data.getInt("crates." + other + ".color"));
        int color = 0;
        while (color < COLORS.length && used.contains(color)) color++;
        if (color == COLORS.length) color = ids().size() % COLORS.length;
        mm.data.set("crates." + id + ".name", name);
        mm.data.set("crates." + id + ".color", color);
        mm.data.set("crates." + id + ".effect", effect);
    }

    /** Creates the crate type if needed. Returns false for an unusable id. */
    private boolean ensure(Player p, String id, String name) {
        if (!id.matches("[a-z0-9]{1,16}") || id.equals("animated")) { msg(p, "&cCrate id: a-z and 0-9 only."); return false; }
        if (!exists(id)) {
            make(id, name.isBlank() ? "&l" + id.toUpperCase() + " CRATE" : name, EFFECTS[ids().size() % EFFECTS.length]);
            mm.save();
        }
        return true;
    }

    private int colorIndex(String id) { return Math.floorMod(mm.data.getInt("crates." + id + ".color"), COLORS.length); }
    private String title(String id) { return color(CODES[colorIndex(id)] + mm.data.getString("crates." + id + ".name", id)); }
    private Material pane(String id) { return Material.valueOf(COLORS[colorIndex(id)].name() + "_STAINED_GLASS_PANE"); }
    private Material box(String id) { return Material.valueOf(COLORS[colorIndex(id)].name() + "_SHULKER_BOX"); }
    private Particle particle(String id) {
        int i = Arrays.asList(EFFECTS).indexOf(mm.data.getString("crates." + id + ".effect", "void"));
        return PARTICLES[Math.max(0, i)];
    }

    String style(Entity e) {
        for (String t : e.getScoreboardTags()) if (t.startsWith("mm_") && !t.equals("mm_animated")) return t.substring(3);
        return "void";
    }

    @SuppressWarnings("unchecked")
    private List<ItemStack> rewards(String id) {
        return new ArrayList<>((List<ItemStack>) (List<?>) mm.data.getList("crates." + id + ".items", new ArrayList<>()));
    }

    // ---------- keys ----------
    ItemStack key(String id, int amount) {
        ItemStack i = item(Material.TRIPWIRE_HOOK, title(id) + " &7KEY", "&7Right click this crate to open it");
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(keyTag, PersistentDataType.STRING, id);
        m.addEnchant(org.bukkit.enchantments.Enchantment.getByKey(NamespacedKey.minecraft("unbreaking")), 1, true);
        i.setItemMeta(m);
        i.setAmount(amount);
        return i;
    }

    private String keyStyle(ItemStack i) {
        return i == null || !i.hasItemMeta() ? null : i.getItemMeta().getPersistentDataContainer().get(keyTag, PersistentDataType.STRING);
    }

    @EventHandler public void noPlacing(BlockPlaceEvent e) { if (keyStyle(e.getItemInHand()) != null) e.setCancelled(true); }
    @EventHandler public void noPickup(EntityPickupItemEvent e) { if (e.getItem().getScoreboardTags().contains("mm_display")) e.setCancelled(true); }
    @EventHandler public void noHopper(InventoryPickupItemEvent e) { if (e.getItem().getScoreboardTags().contains("mm_display")) e.setCancelled(true); }

    // ---------- placing and managing ----------
    /** /sv set shulker <id> [static] */
    void create(Player p, String[] a) {
        if (a.length < 3) { manage(p); return; }
        String id = a[2].toLowerCase();
        if (!ensure(p, id, "")) return;
        place(p, id, a.length > 3 && a[3].equalsIgnoreCase("static"));
    }

    private void place(Player p, String id, boolean still) {
        if (!sv.in(p)) { msg(p, "&cStand in survival or the survival lobby to place a crate."); return; }
        Shulker s = p.getWorld().spawn(p.getLocation().getBlock().getLocation().add(0.5, 0, 0.5), Shulker.class);
        mm.mark(s, "shulker");
        s.addScoreboardTag("mm_" + id);
        if (!still) s.addScoreboardTag("mm_animated");
        paint(s, id);
        msg(p, "&aPlaced " + title(id));
    }

    private void paint(Shulker s, String id) {
        s.setCustomName(title(id));
        s.setColor(COLORS[colorIndex(id)]);
    }

    private void refresh(String id) {
        for (World w : Bukkit.getWorlds())
            for (Shulker s : w.getEntitiesByClass(Shulker.class))
                if ("shulker".equals(mm.botType(s)) && style(s).equals(id)) paint(s, id);
    }

    /** /crate */
    void command(Player p, String cmd, String[] a) {
        if (!p.hasPermission("multimode.admin")) { msg(p, "Buy keys in /shop or claim /daily."); return; }
        if (cmd.equals("key")) {
            Player to = a.length >= 3 && a[0].equalsIgnoreCase("give") ? Bukkit.getPlayerExact(a[1]) : null;
            String id = a.length >= 3 ? a[2].toLowerCase() : "";
            int n = 1;
            try { if (a.length > 3) n = Math.max(1, Math.min(64, Integer.parseInt(a[3]))); } catch (NumberFormatException ignored) { }
            if (to == null || !sv.in(to) || !exists(id)) { msg(p, "&c/key give <player in survival> <crate> [amount]"); return; }
            give(to, key(id, n));
            msg(p, "Key given.");
            return;
        }
        if (a.length >= 2 && a[0].equalsIgnoreCase("create")) {
            String id = a[1].toLowerCase();
            if (ensure(p, id, String.join(" ", Arrays.copyOfRange(a, 2, a.length)))) settings(p, id);
        } else manage(p);
    }

    private void manage(Player p) {
        if (!p.hasPermission("multimode.admin")) return;
        Menu m = new Menu("Crate Manager", 6);
        List<String> ids = ids();
        for (int i = 0; i < Math.min(45, ids.size()); i++) {
            String id = ids.get(i);
            m.set(i, item(box(id), title(id), "&7id: " + id, "&7Rewards: " + rewards(id).size(), "&eClick to edit"), e -> settings(p, id));
        }
        m.set(49, item(Material.NETHER_STAR, "&a&lNew crate"), e -> mm.ask(p, "New crate id (a-z, 0-9)?", id -> {
            if (ensure(p, id.toLowerCase(), "")) settings(p, id.toLowerCase());
        }));
        m.open(p);
    }

    private void settings(Player p, String id) {
        String path = "crates." + id + ".";
        String effect = mm.data.getString(path + "effect", "void");
        new Menu("Crate: " + id, 5).theme(pane(id))
                .set(13, item(box(id), title(id)), null)
                .set(19, item(Material.CHEST, "&6&lRewards", "&7Add or remove prizes"), e -> edit(p, id))
                .set(20, item(Material.NAME_TAG, "&b&lRename", "&7Colour codes with &&"), e -> mm.ask(p, "New crate name?", n -> {
                    mm.data.set(path + "name", n); mm.save(); refresh(id); settings(p, id);
                }))
                .set(21, item(Material.PINK_DYE, "&d&lColour", "&7Click for the next colour"), e -> {
                    mm.data.set(path + "color", (colorIndex(id) + 1) % COLORS.length); mm.save(); refresh(id); settings(p, id);
                })
                .set(22, item(Material.BLAZE_POWDER, "&e&lEffect: " + effect, "&7Click to change"), e -> {
                    mm.data.set(path + "effect", EFFECTS[(Arrays.asList(EFFECTS).indexOf(effect) + 1) % EFFECTS.length]); mm.save(); settings(p, id);
                })
                .set(23, item(Material.TRIPWIRE_HOOK, "&a&lGet a key", "&7Survival only"), e -> { if (sv.in(p)) give(p, key(id, 1)); else msg(p, "&cGo to survival first."); })
                .set(24, item(box(id), "&f&lPlace here", "&7Left: animated", "&7Right: static"), e -> { p.closeInventory(); place(p, id, e.isRightClick()); })
                .set(25, item(Material.TNT, "&c&lDelete", "&7Shift + click"), e -> {
                    if (!e.isShiftClick()) return;
                    for (World w : Bukkit.getWorlds())
                        for (Shulker s : w.getEntitiesByClass(Shulker.class)) if ("shulker".equals(mm.botType(s)) && style(s).equals(id)) s.remove();
                    mm.data.set("crates." + id, null); mm.save(); manage(p);
                })
                .set(40, item(Material.ARROW, "&7Back"), e -> manage(p))
                .open(p);
    }

    void edit(Player p, String id) {
        if (!exists(id)) return;
        List<ItemStack> items = rewards(id);
        Menu m = new Menu("Rewards: click your item to add", 6).theme(pane(id));
        for (int i = 0; i < Math.min(45, items.size()); i++) {
            int n = i;
            m.set(i, items.get(i), e -> { items.remove(n); mm.data.set("crates." + id + ".items", items); mm.save(); edit(p, id); });
        }
        m.set(49, item(Material.ARROW, "&7Back", "&7Click a reward above to remove it"), e -> settings(p, id));
        m.onOwnItem = s -> {
            if (items.size() >= 45) return;
            items.add(s); mm.data.set("crates." + id + ".items", items); mm.save(); edit(p, id);
        };
        m.open(p);
    }

    // ---------- opening ----------
    void use(Player p, Entity crate) {
        if (!sv.in(p)) return;
        String id = style(crate);
        if (!exists(id)) { msg(p, "&cThis crate was deleted."); return; }
        List<ItemStack> items = rewards(id);
        if (items.isEmpty()) { msg(p, "This crate has no rewards yet. OP: sneak + left click to add."); return; }
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!id.equals(keyStyle(held))) {
            Menu m = new Menu("Preview", 6).theme(pane(id));
            for (int i = 0; i < Math.min(54, items.size()); i++) m.set(i, items.get(i), null);
            m.open(p);
            msg(p, "Hold the " + title(id) + " &7key to open it.");
            return;
        }
        if (opening.contains(p.getUniqueId()) || busy.contains(crate.getUniqueId())) { msg(p, "&cWait for it to finish opening."); return; }
        ItemStack prize = items.get(new Random().nextInt(items.size())).clone();
        held.setAmount(held.getAmount() - 1);
        // saved now, handed out after the animation, so a restart can't lose it
        String path = "sv.pending." + p.getUniqueId();
        List<Object> waiting = new ArrayList<>(mm.data.getList(path, new ArrayList<>()));
        waiting.add(prize);
        mm.data.set(path, waiting);
        mm.save();
        opening.add(p.getUniqueId());
        busy.add(crate.getUniqueId());
        animate(p, (Shulker) crate, id, items, prize);
    }

    /** A spinning reel that slows down onto the prize, while the shulker opens and the prize rises out of it. */
    private void animate(Player p, Shulker s, String id, List<ItemStack> items, ItemStack prize) {
        final int steps = 30;
        Random r = new Random();
        List<ItemStack> reel = new ArrayList<>();
        for (int i = 0; i < steps + 9; i++) reel.add(items.get(r.nextInt(items.size())));
        reel.set(steps + 4, prize);
        Menu menu = new Menu("Opening...", 3).theme(pane(id));
        for (int i = 0; i < 9; i++) menu.set(9 + i, reel.get(i), null);
        menu.set(4, item(Material.HOPPER, "&e&l\u25bc"), null);
        menu.set(22, item(Material.NETHER_STAR, "&e&l\u25b2"), null);
        menu.open(p);
        p.playSound(s.getLocation(), "block.shulker_box.open", 1, 1);
        new BukkitRunnable() {
            int t, step, next = 1, done;
            double angle;
            Item display;

            @Override public void run() {
                t++;
                angle += 0.35;
                if (!p.isOnline() || !s.isValid()) { stop(); return; }
                peek(s, Math.min(1f, t / 30f));
                for (int k = 0; k < 2; k++) {
                    double a = angle + k * Math.PI;
                    s.getWorld().spawnParticle(particle(id), s.getLocation().add(Math.cos(a) * 1.1, (t % 40) / 18.0, Math.sin(a) * 1.1), 2, 0.02, 0.02, 0.02, 0);
                }
                if (step < steps) {
                    if (t < next) return;
                    step++;
                    next = t + 1 + step * step / 130;
                    for (int i = 0; i < 9; i++) menu.getInventory().setItem(9 + i, reel.get(step + i));
                    p.playSound(p.getLocation(), "block.note_block.hat", 1, 0.8f + step / 30f);
                    return;
                }
                if (done == 0) reveal();
                if (++done > 40) stop();
                else if (display != null) display.teleport(s.getLocation().add(0, 1.3 + Math.min(done, 20) / 40.0, 0));
            }

            private void reveal() {
                display = s.getWorld().dropItem(s.getLocation().add(0, 1.3, 0), prize.clone());
                display.setPickupDelay(32767);
                display.setGravity(false);
                display.setPersistent(false);
                display.setVelocity(new Vector());
                display.addScoreboardTag("mm_display");
                display.setCustomName(color("&e&l") + name(prize));
                display.setCustomNameVisible(true);
                displays.add(display);
                for (int i = 0; i < 9; i++) if (i != 4) menu.getInventory().setItem(9 + i, item(pane(id), " "));
                s.getWorld().spawnParticle(particle(id), s.getLocation().add(0, 1.5, 0), 100, 0.8, 0.8, 0.8, 0.05);
                p.sendTitle(color("&a&l") + name(prize), color("&7x" + prize.getAmount()), 5, 30, 10);
                p.playSound(p.getLocation(), "entity.player.levelup", 1, 1);
                p.playSound(p.getLocation(), "entity.firework_rocket.blast", 1, 1);
            }

            private void stop() {
                cancel();
                if (display != null) { display.remove(); displays.remove(display); }
                if (s.isValid()) peek(s, 0);
                opening.remove(p.getUniqueId());
                busy.remove(s.getUniqueId());
            }
        }.runTaskTimer(mm, 1, 1);
    }

    private static String name(ItemStack i) {
        return i.hasItemMeta() && i.getItemMeta().hasDisplayName() ? i.getItemMeta().getDisplayName() : pretty(i.getType());
    }

    private static void peek(Shulker s, float v) {
        try { s.setPeek(v); } catch (NoSuchMethodError ignored) { }
    }

    private void idle() {
        tick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            String path = "sv.pending." + p.getUniqueId();
            if (sv.in(p) && !opening.contains(p.getUniqueId()) && mm.data.contains(path)) {
                for (Object o : mm.data.getList(path)) give(p, ((ItemStack) o).clone());
                mm.data.set(path, null);
                mm.save();
            }
        }
        for (World w : Bukkit.getWorlds()) {
            if (w.getPlayers().isEmpty()) continue;
            for (Shulker s : w.getEntitiesByClass(Shulker.class)) {
                if (!"shulker".equals(mm.botType(s)) || !s.getScoreboardTags().contains("mm_animated") || busy.contains(s.getUniqueId())) continue;
                double a = tick / 2.0;
                w.spawnParticle(particle(style(s)), s.getLocation().add(Math.cos(a) * 0.9, 0.6 + Math.sin(a / 2) * 0.4, Math.sin(a) * 0.9), 3, 0.05, 0.05, 0.05, 0.01);
                if (tick % 8 == 0) peek(s, (tick / 8) % 2 == 0 ? 0.6f : 0);
            }
        }
    }
}
