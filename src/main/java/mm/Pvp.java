package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

public class Pvp implements Listener {
    private final MultiMode mm;
    private final Set<UUID> ffa = new HashSet<>();
    private final Map<UUID, UUID> duel = new HashMap<>();
    private final Map<UUID, String> arenaOf = new HashMap<>();
    private final Map<UUID, UUID> invites = new HashMap<>();

    Pvp(MultiMode mm) { this.mm = mm; }

    boolean busy(Player p) { return duel.containsKey(p.getUniqueId()) || ffa.contains(p.getUniqueId()); }

    private ItemStack tagged(ItemStack i, String tag) {
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(mm.itemKey, PersistentDataType.STRING, tag);
        i.setItemMeta(m);
        return i;
    }

    private String tag(ItemStack i) {
        return i == null || !i.hasItemMeta() ? null : i.getItemMeta().getPersistentDataContainer().get(mm.itemKey, PersistentDataType.STRING);
    }

    /** Gives the three lobby items. The first time it replaces real items, a copy is kept in data.yml. */
    void hubItems(Player p) {
        if (!mm.isLobby(p.getWorld())) return;
        String backup = "backup." + p.getUniqueId();
        if (!mm.data.contains(backup) && Arrays.stream(p.getInventory().getContents()).anyMatch(x -> x != null && tag(x) == null)) {
            mm.data.set(backup, Arrays.asList(p.getInventory().getContents()));
            mm.save();
        }
        p.getInventory().clear();
        heal(p);
        if (p.getGameMode() != GameMode.CREATIVE) p.setGameMode(GameMode.ADVENTURE);
        ItemStack sword = item(Material.DIAMOND_SWORD, "&b&lPvP Menu &7(right click)");
        ItemMeta m = sword.getItemMeta();
        m.addEnchant(Enchantment.getByKey(NamespacedKey.minecraft("sharpness")), 1, true);
        sword.setItemMeta(m);
        p.getInventory().setItem(0, tagged(sword, "menu"));
        p.getInventory().setItem(1, tagged(item(Material.CHEST, "&6&lKits"), "kits"));
        p.getInventory().setItem(2, tagged(head(p, "&a&lMy Profile"), "profile"));
    }

    private ItemStack head(Player p, String name) {
        ItemStack h = item(Material.PLAYER_HEAD, name);
        SkullMeta m = (SkullMeta) h.getItemMeta();
        m.setOwningPlayer(p);
        h.setItemMeta(m);
        return h;
    }

    int stat(UUID id, String s) { return mm.data.getInt("stats." + id + "." + s); }
    private void bump(UUID id, String s) { mm.data.set("stats." + id + "." + s, stat(id, s) + 1); mm.save(); }

    private void mainMenu(Player p) {
        Menu m = new Menu("PvP", 3)
                .set(11, head(p, "&aMy Profile"), e -> profile(p))
                .set(13, item(Material.IRON_SWORD, "&cDuel a player"), e -> challengeList(p))
                .set(15, item(Material.DIAMOND_AXE, "&6Free For All"), e -> joinFfa(p));
        if (p.hasPermission("multimode.admin")) m.set(22, item(Material.COMMAND_BLOCK, "&dOwner setup"), e -> setup(p));
        m.open(p);
    }

    void profile(Player p) {
        UUID id = p.getUniqueId();
        new Menu("Profile", 1).set(4, head(p, "&a" + p.getName()), null)
                .set(2, item(Material.DIAMOND_SWORD, "&cPvP", "&7Kills: " + stat(id, "kills"), "&7Deaths: " + stat(id, "deaths"), "&7Duel wins: " + stat(id, "wins")), null)
                .set(6, item(Material.GOLD_INGOT, "&6Other", "&7Coins: " + mm.sv.money(id), "&7BedWars wins: " + stat(id, "bwwins"), "&7Kit: " + kitName(id)), null)
                .open(p);
    }

    private Set<String> names(String path) {
        var s = mm.data.getConfigurationSection(path);
        return s == null ? new LinkedHashSet<>() : s.getKeys(false);
    }

    private String kitName(UUID id) {
        String k = mm.data.getString("pvp.choice." + id);
        return k != null && names("pvp.kits").contains(k) ? k : "default";
    }

    private void kits(Player p) {
        Menu m = new Menu("Choose a kit", 4);
        boolean admin = p.hasPermission("multimode.admin");
        int i = 0;
        for (String k : names("pvp.kits")) {
            if (i >= 36) break;
            m.set(i++, item(Material.CHEST, "&6" + k, "&7Click to select", admin ? "&8Shift+right click: delete" : ""), e -> {
                if (admin && e.isShiftClick() && e.isRightClick()) mm.data.set("pvp.kits." + k, null);
                else { mm.data.set("pvp.choice." + p.getUniqueId(), k); msg(p, "Kit: " + k); }
                mm.save();
                p.closeInventory();
            });
        }
        if (i == 0) m.set(13, item(Material.BARRIER, "&7No custom kits yet (default iron kit is used)"), null);
        m.open(p);
    }

    private void setup(Player p) {
        new Menu("Owner setup", 1)
                .set(0, item(Material.CHEST, "&6Save my inventory as a kit", "&7Use creative mode to fill it first"), e -> {
                    List<ItemStack> items = Arrays.stream(p.getInventory().getContents()).map(x -> x == null || tag(x) != null ? null : x.clone()).toList();
                    mm.ask(p, "Kit name?", n -> {
                        if (!n.matches("[A-Za-z0-9_-]{1,20}")) { msg(p, "&cLetters and numbers only."); return; }
                        mm.data.set("pvp.kits." + n, items);
                        mm.save();
                        msg(p, "Kit saved.");
                    });
                })
                .set(2, item(Material.RED_BANNER, "&cDuel area: point A"), e -> mm.ask(p, "Stand at point A, then type the area name", n -> point(p, n, "a")))
                .set(3, item(Material.BLUE_BANNER, "&9Duel area: point B"), e -> mm.ask(p, "Stand at point B, then type the area name", n -> point(p, n, "b")))
                .set(5, item(Material.BEACON, "&eSet FFA spawn here"), e -> {
                    if (!mm.isLobby(p.getWorld())) { msg(p, "&cMust be in the lobby world."); return; }
                    mm.data.set("pvp.ffa", loc(p.getLocation()));
                    mm.save();
                    p.closeInventory();
                    msg(p, "FFA spawn set.");
                })
                .set(8, item(Material.BARRIER, "&cDelete all duel areas"), e -> { mm.data.set("pvp.arenas", null); mm.save(); p.closeInventory(); })
                .open(p);
    }

    private void point(Player p, String name, String which) {
        if (!mm.isLobby(p.getWorld()) || !name.matches("[A-Za-z0-9_-]{1,20}")) { msg(p, "&cStand in the lobby world and use a simple name."); return; }
        mm.data.set("pvp.arenas." + name + "." + which, loc(p.getLocation()));
        mm.save();
        msg(p, "Point " + which.toUpperCase() + " saved for " + name);
    }

    private void equip(Player p) {
        heal(p);
        p.closeInventory();
        p.setGameMode(GameMode.SURVIVAL);
        var inv = p.getInventory();
        inv.clear();
        List<?> kit = mm.data.getList("pvp.kits." + kitName(p.getUniqueId()));
        if (kit != null) { inv.setContents(kit.toArray(new ItemStack[0])); return; }
        inv.setArmorContents(new ItemStack[]{new ItemStack(Material.IRON_BOOTS), new ItemStack(Material.IRON_LEGGINGS),
                new ItemStack(Material.IRON_CHESTPLATE), new ItemStack(Material.IRON_HELMET)});
        inv.addItem(new ItemStack(Material.IRON_SWORD), new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 16), new ItemStack(Material.GOLDEN_APPLE, 2));
    }

    private void joinFfa(Player p) {
        Location l = loc(mm.data.getString("pvp.ffa"));
        if (l == null) { msg(p, "&cThe owner hasn't set an FFA spawn."); return; }
        if (busy(p) || !mm.isLobby(p.getWorld())) return;
        p.teleport(l);
        equip(p);
        ffa.add(p.getUniqueId());
        msg(p, "You joined FFA. /lobby to leave.");
    }

    private void challengeList(Player p) {
        Menu m = new Menu("Challenge who?", 6);
        int i = 0;
        for (Player q : p.getWorld().getPlayers()) {
            if (q == p || busy(q) || i >= 54) continue;
            m.set(i++, head(q, "&e" + q.getName()), e -> {
                p.closeInventory();
                invites.put(q.getUniqueId(), p.getUniqueId());
                msg(p, "Challenge sent.");
                msg(q, p.getName() + " challenged you. Right click your &bPvP Menu &7sword to answer.");
            });
        }
        if (i == 0) m.set(22, item(Material.BARRIER, "&7Nobody is free"), null);
        m.open(p);
    }

    private boolean answerInvite(Player p) {
        UUID from = invites.get(p.getUniqueId());
        Player q = from == null ? null : Bukkit.getPlayer(from);
        if (q == null || busy(q) || !mm.isLobby(q.getWorld())) { invites.remove(p.getUniqueId()); return false; }
        new Menu("Duel with " + q.getName() + "?", 1)
                .set(3, item(Material.LIME_WOOL, "&aAccept"), e -> { p.closeInventory(); if (invites.remove(p.getUniqueId(), from)) startDuel(q, p); })
                .set(5, item(Material.RED_WOOL, "&cDecline"), e -> { p.closeInventory(); invites.remove(p.getUniqueId()); msg(q, p.getName() + " declined."); })
                .open(p);
        return true;
    }

    private void startDuel(Player a, Player b) {
        if (!a.isOnline() || busy(a) || busy(b) || !mm.isLobby(a.getWorld()) || !mm.isLobby(b.getWorld())) return;
        for (String n : names("pvp.arenas")) {
            Location x = loc(mm.data.getString("pvp.arenas." + n + ".a")), y = loc(mm.data.getString("pvp.arenas." + n + ".b"));
            if (x == null || y == null || arenaOf.containsValue(n)) continue;
            a.teleport(x);
            b.teleport(y);
            equip(a);
            equip(b);
            duel.put(a.getUniqueId(), b.getUniqueId());
            duel.put(b.getUniqueId(), a.getUniqueId());
            arenaOf.put(a.getUniqueId(), n);
            arenaOf.put(b.getUniqueId(), n);
            return;
        }
        msg(a, "&cNo free duel area.");
        msg(b, "&cNo free duel area.");
    }

    private void backToHub(Player p) {
        ffa.remove(p.getUniqueId());
        duel.remove(p.getUniqueId());
        arenaOf.remove(p.getUniqueId());
        if (mm.lobby() != null) p.teleport(mm.lobby());
        hubItems(p);
    }

    private void lose(Player p, Player killer) {
        UUID opp = duel.get(p.getUniqueId());
        if (opp != null) {
            Player w = Bukkit.getPlayer(opp);
            bump(opp, "wins");
            bump(opp, "kills");
            if (w != null) { msg(w, "&aYou won the duel!"); backToHub(w); }
        } else if (killer != null && killer != p && ffa.contains(killer.getUniqueId())) {
            bump(killer.getUniqueId(), "kills");
            heal(killer);
            msg(killer, "&aYou killed " + p.getName());
        }
        bump(p.getUniqueId(), "deaths");
        msg(p, "&cYou were defeated.");
        backToHub(p);
    }

    void forfeit(Player p) { if (busy(p)) lose(p, null); }

    void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) if (busy(p)) backToHub(p);
    }

    @EventHandler public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String w = p.getWorld().getName();
        if (mm.lobby() == null || w.equals(mm.data.getString("sv.world")) || w.equals(mm.data.getString("sv.lobbyworld"))) return;
        p.teleport(mm.lobby());
        hubItems(p);
    }

    @EventHandler public void arrive(PlayerChangedWorldEvent e) {
        // next tick, so the survival inventory has been saved first
        if (mm.isEnabled()) Bukkit.getScheduler().runTask(mm, () -> { if (!busy(e.getPlayer())) hubItems(e.getPlayer()); });
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        forfeit(e.getPlayer());
        invites.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler public void use(PlayerInteractEvent e) {
        String t = tag(e.getItem());
        if (t == null || !e.getAction().name().startsWith("RIGHT")) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!mm.isLobby(p.getWorld())) return;
        if (t.equals("menu")) { if (!answerInvite(p)) mainMenu(p); }
        else if (t.equals("kits")) kits(p);
        else profile(p);
    }

    private boolean guarded(Player p) {
        return mm.isLobby(p.getWorld()) && !busy(p) && p.getGameMode() != GameMode.CREATIVE;
    }

    private boolean protect(Player p) {
        return mm.isLobby(p.getWorld()) && !(p.getGameMode() == GameMode.CREATIVE && p.hasPermission("multimode.admin"));
    }

    @EventHandler public void drop(PlayerDropItemEvent e) {
        if (guarded(e.getPlayer()) || (mm.isLobby(e.getPlayer().getWorld()) && busy(e.getPlayer()))) e.setCancelled(true);
    }
    @EventHandler public void pickup(EntityPickupItemEvent e) { if (e.getEntity() instanceof Player p && guarded(p)) e.setCancelled(true); }
    @EventHandler public void swap(PlayerSwapHandItemsEvent e) { if (guarded(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void click(InventoryClickEvent e) { if (e.getWhoClicked() instanceof Player p && guarded(p)) e.setCancelled(true); }
    @EventHandler public void place(BlockPlaceEvent e) { if (protect(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void broken(BlockBreakEvent e) { if (protect(e.getPlayer())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH) public void damage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !mm.isLobby(p.getWorld())) return;
        if (!busy(p)) { e.setCancelled(true); return; }
        Player k = null;
        if (e instanceof EntityDamageByEntityEvent by) {
            if (by.getDamager() instanceof Player d) k = d;
            else if (by.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player d) k = d;
            if (k != null && k != p) {
                boolean allowed = p.getUniqueId().equals(duel.get(k.getUniqueId())) || (ffa.contains(k.getUniqueId()) && ffa.contains(p.getUniqueId()));
                if (!allowed) { e.setCancelled(true); return; }
            }
        }
        if (e.getFinalDamage() >= p.getHealth()) { e.setCancelled(true); lose(p, k); }
    }

    @EventHandler public void hunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && mm.isLobby(p.getWorld())) e.setCancelled(true);
    }
}
