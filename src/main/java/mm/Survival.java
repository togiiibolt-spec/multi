package mm;

import static mm.MultiMode.*;
import java.io.File;
import java.util.*;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public class Survival implements Listener {
    private final MultiMode mm;
    final Shop shop;
    private final Map<UUID, UUID> tpa = new HashMap<>();
    private final Set<UUID> diedInSurvival = new HashSet<>();
    private final Map<UUID, Long> rtpAt = new HashMap<>();
    private final Map<UUID, Location> back = new HashMap<>();
    final Crates crates;

    Survival(MultiMode mm) {
        this.mm = mm;
        shop = new Shop(mm, "sv.shop", true);
        if (!mm.data.contains("sv.shop")) {
            shop.add(Material.BREAD, 8, "coins", 40);
            shop.add(Material.OAK_LOG, 16, "coins", 80);
            shop.add(Material.TORCH, 32, "coins", 50);
            shop.add(Material.IRON_INGOT, 8, "coins", 160);
            shop.add(Material.DIAMOND, 1, "coins", 200);
            shop.store();
        }
        if (!mm.data.contains("sv.sell")) {
            Map.of("COBBLESTONE", 1, "OAK_LOG", 3, "WHEAT", 3, "CARROT", 2, "POTATO", 2, "COAL", 4, "IRON_INGOT", 10,
                    "GOLD_INGOT", 14, "DIAMOND", 80, "EMERALD", 40).forEach((k, v) -> mm.data.set("sv.sell." + k, v));
            mm.save();
        }
        crates = new Crates(mm, this);
        if (!mm.data.getBoolean("sv.keyshop")) {
            for (String st : crates.ids()) if (shop.entries.size() < 54) shop.entries.add(new Shop.Entry(crates.key(st, 1), "coins", 500));
            mm.data.set("sv.keyshop", true);
            shop.store();
        }
        if (world() != null) makeLobby(mm.data.getString("sv.world"));
    }

    private World world() {
        String n = mm.data.getString("sv.world");
        return n == null ? null : Bukkit.getWorld(n);
    }

    private World lobbyWorld() {
        String n = mm.data.getString("sv.lobbyworld");
        return n == null ? null : Bukkit.getWorld(n);
    }

    private boolean isSv(World w) { return w.equals(world()) || w.equals(lobbyWorld()); }
    boolean in(Player p) { return isSv(p.getWorld()); }
    boolean inLobby(Player p) { return p.getWorld().equals(lobbyWorld()); }
    private Location lobbySpawn() { return new Location(lobbyWorld(), 0.5, 101, 0.5, 0, 0); }

    /** A separate floating lobby that shares the survival inventory. */
    private void makeLobby(String name) {
        String n = mm.data.getString("sv.lobbyworld", name + "_lobby");
        World w = MultiMode.voidWorld(n);
        mm.data.set("sv.lobbyworld", n);
        if (!mm.data.getBoolean("sv.lobbybuilt")) {
            for (int x = -10; x <= 10; x++)
                for (int z = -10; z <= 10; z++) {
                    double r = Math.sqrt(x * x + z * z);
                    if (r > 10.3) continue;
                    w.getBlockAt(x, 100, z).setType(r > 9 ? Material.SEA_LANTERN : r > 3 ? Material.STONE_BRICKS : Material.POLISHED_ANDESITE, false);
                }
            w.setSpawnLocation(0, 101, 0);
            mm.spawnBot(new Location(w, 0.5, 101, 6.5, 180, 0), "rtp", "Steve");
            mm.data.set("sv.lobbybuilt", true);
        }
        mm.save();
    }

    long money(UUID id) { return mm.data.getLong("money." + id); }
    private void money(UUID id, long add) { mm.data.set("money." + id, money(id) + add); mm.save(); }

    void enter(Player p) {
        if (lobbyWorld() == null) { msg(p, "&cSurvival isn't set up yet."); return; }
        if (mm.pvp.busy(p)) return;
        mm.bw.leave(p, false);
        p.teleport(lobbySpawn());
        rtpMenu(p);
    }

    void rtpMenu(Player p) {
        if (!in(p)) return;
        new Menu("Survival", 3)
                .set(11, item(Material.ENDER_PEARL, "&b&lRANDOM TELEPORT", "&7Jump into the survival world"), e -> { p.closeInventory(); rtp(p); })
                .set(13, item(Material.EMERALD, "&a&lShop", "&7Buy items and crate keys"), e -> shop.open(p, this::buy))
                .set(15, item(Material.CHEST, "&6&lAuction House"), e -> auctions(p, 0))
                .open(p);
    }

    private void rtp(Player p) {
        if (!in(p) || world() == null) { msg(p, "&cGo to survival first."); return; }
        long wait = rtpAt.getOrDefault(p.getUniqueId(), 0L) + 30_000 - System.currentTimeMillis();
        if (wait > 0) { msg(p, "&cWait " + (wait / 1000 + 1) + "s."); return; }
        Random r = new Random();
        double half = Math.min(3000, world().getWorldBorder().getSize() / 2 - 16);
        Location c = world().getSpawnLocation();
        for (int i = 0; i < 20; i++) {
            int x = c.getBlockX() + (int) ((r.nextDouble() * 2 - 1) * half), z = c.getBlockZ() + (int) ((r.nextDouble() * 2 - 1) * half);
            org.bukkit.block.Block b = world().getHighestBlockAt(x, z);
            if (!b.getType().isSolid() || b.getType().name().contains("LEAVES") || b.getType() == Material.MAGMA_BLOCK
                    || b.getType() == Material.CACTUS) continue;
            if (b.getRelative(0, 1, 0).isLiquid() || b.getRelative(0, 2, 0).getType().isSolid()) continue;
            rtpAt.put(p.getUniqueId(), System.currentTimeMillis());
            p.setFallDistance(0);
            p.teleport(b.getLocation().add(0.5, 1, 0.5));
            msg(p, "&aTeleported to &f" + x + ", " + z);
            return;
        }
        msg(p, "&cNo safe spot found, try again.");
    }

    // ---------- separate survival inventory ----------
    private File file(Player p) { return new File(mm.getDataFolder(), "profiles/" + p.getUniqueId() + ".yml"); }

    @EventHandler public void changedWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        boolean from = isSv(e.getFrom()), to = in(p);
        if (from && !to) {
            p.closeInventory();
            YamlConfiguration y = new YamlConfiguration();
            y.set("stored", true);
            y.set("items", Arrays.asList(p.getInventory().getContents()));
            y.set("level", p.getLevel());
            y.set("exp", p.getExp());
            y.set("health", Math.max(1, p.getHealth()));
            y.set("food", p.getFoodLevel());
            mm.saveYaml(y, file(p));
            p.getInventory().clear();
            p.setLevel(0);
            p.setExp(0);
            heal(p);
            p.setGameMode(GameMode.ADVENTURE);
        } else if (!from && to) {
            p.getInventory().clear();
            heal(p);
            p.setGameMode(GameMode.SURVIVAL);
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file(p));
            if (y.getBoolean("stored")) {
                p.getInventory().setContents(y.getList("items").toArray(new ItemStack[0]));
                p.setLevel(y.getInt("level"));
                p.setExp((float) y.getDouble("exp"));
                p.setHealth(Math.min(20, y.getDouble("health")));
                p.setFoodLevel(y.getInt("food"));
                y.set("stored", false);
                mm.saveYaml(y, file(p));
            }
        } else {
            if (to) p.setGameMode(inLobby(p) ? GameMode.ADVENTURE : GameMode.SURVIVAL);
            return;
        }
        if (to && inLobby(p)) p.setGameMode(GameMode.ADVENTURE);
        p.saveData();
    }

    @EventHandler public void death(PlayerDeathEvent e) { if (in(e.getEntity())) { diedInSurvival.add(e.getEntity().getUniqueId()); back.put(e.getEntity().getUniqueId(), e.getEntity().getLocation()); } }

    @EventHandler(priority = EventPriority.HIGH) public void respawn(PlayerRespawnEvent e) {
        if (!diedInSurvival.remove(e.getPlayer().getUniqueId()) || world() == null) return;
        if (!e.getRespawnLocation().getWorld().equals(world()) && lobbyWorld() != null) e.setRespawnLocation(lobbySpawn());
    }

    @EventHandler public void portal(PlayerPortalEvent e) {
        if (isSv(e.getFrom().getWorld())) e.setCancelled(true);
    }

    // ---------- lobby protection ----------
    private boolean locked(Player p) {
        return inLobby(p) && !(p.getGameMode() == GameMode.CREATIVE && p.hasPermission("multimode.admin"));
    }
    @EventHandler public void place(org.bukkit.event.block.BlockPlaceEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void breaking(org.bukkit.event.block.BlockBreakEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void bucket(PlayerBucketEmptyEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void hurt(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && inLobby(p)) e.setCancelled(true);
    }
    @EventHandler public void fall(PlayerMoveEvent e) {
        if (e.getTo() != null && e.getTo().getY() < 80 && inLobby(e.getPlayer())) {
            e.getPlayer().setFallDistance(0);
            e.getPlayer().teleport(lobbySpawn());
        }
    }

    // ---------- commands ----------
    void command(Player p, String cmd, String[] a) {
        if (cmd.equals("sv")) { admin(p, a); return; }
        UUID id = p.getUniqueId();
        if (cmd.equals("bal")) { msg(p, "Balance: &6" + money(id)); return; }
        if (cmd.equals("pay")) {
            Player to = a.length == 2 ? Bukkit.getPlayerExact(a[0]) : null;
            long n = a.length == 2 ? number(a[1]) : 0;
            if (to == null || to == p || n < 1 || n > money(id)) { msg(p, "&c/pay <online player> <amount you have>"); return; }
            money(id, -n);
            money(to.getUniqueId(), n);
            msg(p, "Sent " + n + " to " + to.getName());
            msg(to, "Received " + n + " from " + p.getName());
            return;
        }
        if (cmd.equals("stats")) { mm.pvp.profile(p); return; }
        if (cmd.equals("top")) { top(p); return; }
        if (cmd.equals("key")) { crates.command(p, "key", a); return; }
        if (cmd.equals("slobby")) { enter(p); return; }
        if (!in(p)) { msg(p, "&cThat only works in survival."); return; }
        switch (cmd) {
            case "rtp" -> rtp(p);
            case "craft" -> p.openWorkbench(null, true);
            case "ec" -> p.openInventory(p.getEnderChest());
            case "trash" -> p.openInventory(Bukkit.createInventory(null, 36, "Trash (items are deleted)"));
            case "hat" -> {
                var inv = p.getInventory();
                ItemStack held = inv.getItemInMainHand(), hat = inv.getHelmet();
                inv.setHelmet(held.getType().isAir() ? null : held);
                inv.setItemInMainHand(hat);
            }
            case "back" -> {
                Location l = back.remove(id);
                if (l == null) msg(p, "&cNo death location.");
                else p.teleport(l);
            }
            case "shop" -> shop.open(p, this::buy);
            case "sell" -> {
                if (a.length == 1 && a[0].equalsIgnoreCase("all")) sell(p, true);
                else if (a.length == 1 && a[0].equalsIgnoreCase("hand")) sell(p, false);
                else msg(p, "/sell hand | /sell all");
            }
            case "ah" -> {
                if (a.length == 2 && a[0].equalsIgnoreCase("sell")) list(p, number(a[1]));
                else auctions(p, 0);
            }
            case "sethome" -> { if (inLobby(p)) { msg(p, "&cNot in the lobby."); return; } mm.data.set("sv.home." + id, loc(p.getLocation())); mm.save(); msg(p, "Home set."); }
            case "home" -> {
                Location l = loc(mm.data.getString("sv.home." + id));
                if (l == null || !l.getWorld().equals(world())) msg(p, "&cUse /sethome first.");
                else p.teleport(l);
            }
            case "daily" -> {
                long left = mm.data.getLong("sv.daily." + id) + 86_400_000L - System.currentTimeMillis();
                if (left > 0) msg(p, "Come back in " + (left / 3_600_000 + 1) + "h.");
                else {
                    mm.data.set("sv.daily." + id, System.currentTimeMillis());
                    money(id, 250);
                    List<String> all = crates.ids();
                    if (!all.isEmpty()) give(p, crates.key(all.get(new Random().nextInt(all.size())), 1));
                    msg(p, "&a+250 coins" + (all.isEmpty() ? "" : " and 1 crate key"));
                }
            }
            case "tpa" -> {
                Player to = a.length == 1 ? Bukkit.getPlayerExact(a[0]) : null;
                if (to == null || to == p || !in(to)) { msg(p, "&cThat player isn't in survival."); return; }
                tpa.put(to.getUniqueId(), id);
                msg(to, p.getName() + " wants to teleport to you: &f/tpaccept");
                msg(p, "Request sent.");
            }
            case "tpaccept" -> {
                UUID from = tpa.remove(id);
                Player q = from == null ? null : Bukkit.getPlayer(from);
                if (q == null || !in(q)) msg(p, "&cNo request."); else q.teleport(p);
            }
        }
    }

    private static long number(String s) {
        try { long n = Long.parseLong(s); return n > 0 && n <= 1_000_000_000L ? n : 0; }
        catch (NumberFormatException e) { return 0; }
    }

    private void admin(Player p, String[] a) {
        if (!p.hasPermission("multimode.admin")) { msg(p, "&cNo permission."); return; }
        if (a.length < 2 || !a[0].equalsIgnoreCase("set")) {
            msg(p, "/sv set <world> | set shulker <crate> [static] | set economybot | set sellprice <coins> | set botname <name> | set econame <name>");
            return;
        }
        String what = a[1].toLowerCase(), rest = String.join(" ", Arrays.copyOfRange(a, 2, a.length));
        switch (what) {
            case "botname" -> mm.rename("svjoin", rest);
            case "econame" -> mm.rename("eco", rest);
            case "sellprice" -> {
                Material m = p.getInventory().getItemInMainHand().getType();
                if (m.isAir() || number(rest) == 0) { msg(p, "&cHold an item: /sv set sellprice <coins>"); return; }
                mm.data.set("sv.sell." + m.name(), number(rest));
                mm.save();
                msg(p, "Sell price of " + pretty(m) + " = " + rest);
            }
            case "economybot" -> {
                if (!in(p)) { msg(p, "&cStand in the survival world."); return; }
                mm.spawnBot(p.getLocation(), "eco", p.getName());
            }
            case "shulker" -> {
                if (!in(p)) { msg(p, "&cStand in survival or the survival lobby."); return; }
                crates.create(p, a);
            }
            default -> {
                if (world() != null) { msg(p, "&cA survival world already exists."); return; }
                if (!mm.isLobby(p.getWorld())) { msg(p, "&cRun /mm setlobby first, then use this in the lobby."); return; }
                if (mm.badWorldName(p, what) || mm.badWorldName(p, what + "_lobby")) return;
                Location at = p.getLocation();
                msg(p, "Generating world, the server may pause...");
                new WorldCreator(what).createWorld();
                mm.data.set("sv.world", what);
                makeLobby(what);
                mm.spawnBot(at, "svjoin", p.getName());
                msg(p, "&aSurvival world and lobby bot created.");
            }
        }
    }

    private void top(Player p) {
        var sec = mm.data.getConfigurationSection("money");
        msg(p, "&6&lRichest players");
        if (sec == null) return;
        List<String> ids = new ArrayList<>(sec.getKeys(false));
        ids.sort((a, b) -> Long.compare(sec.getLong(b), sec.getLong(a)));
        for (int i = 0; i < Math.min(10, ids.size()); i++)
            msg(p, "&e#" + (i + 1) + " &f" + Bukkit.getOfflinePlayer(UUID.fromString(ids.get(i))).getName() + " &6" + sec.getLong(ids.get(i)));
    }

    // ---------- economy ----------
    void ecoMenu(Player p) {
        if (!in(p)) return;
        new Menu("Economy", 1)
                .set(2, item(Material.EMERALD, "&aShop"), e -> shop.open(p, this::buy))
                .set(4, item(Material.GOLD_INGOT, "&6Sell all", "&7Balance: " + money(p.getUniqueId())), e -> { p.closeInventory(); sell(p, true); })
                .set(6, item(Material.CHEST, "&bAuction House", "&7Sell with /ah sell <price>"), e -> auctions(p, 0))
                .open(p);
    }

    void buy(Player p, Shop.Entry e) {
        if (!in(p)) return;
        if (money(p.getUniqueId()) < e.price) { msg(p, "&cNot enough coins."); return; }
        money(p.getUniqueId(), -e.price);
        give(p, e.item.clone());
    }

    private void sell(Player p, boolean all) {
        if (!in(p)) return;
        long total = 0;
        var inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            if (!all && i != inv.getHeldItemSlot()) continue;
            ItemStack s = inv.getItem(i);
            if (s == null || s.hasItemMeta()) continue; // never sell renamed or enchanted items
            long price = mm.data.getLong("sv.sell." + s.getType().name());
            if (price <= 0) continue;
            total += price * s.getAmount();
            inv.setItem(i, null);
        }
        if (total == 0) msg(p, "&cNothing sellable.");
        else { money(p.getUniqueId(), total); msg(p, "&aSold for " + total + " coins."); }
    }

    private void list(Player p, long price) {
        ItemStack held = p.getInventory().getItemInMainHand();
        var sec = mm.data.getConfigurationSection("ah");
        long mine = sec == null ? 0 : sec.getKeys(false).stream().filter(k -> p.getUniqueId().toString().equals(sec.getString(k + ".seller"))).count();
        if (price == 0 || held.getType().isAir() || mine >= 5) { msg(p, "&cHold an item and use /ah sell <price> (max 5 listings)."); return; }
        String key = "ah." + UUID.randomUUID();
        mm.data.set(key + ".seller", p.getUniqueId().toString());
        mm.data.set(key + ".price", price);
        mm.data.set(key + ".item", held.clone());
        p.getInventory().setItemInMainHand(null);
        mm.save();
        msg(p, "Listed for " + price + " coins.");
    }

    private void auctions(Player p, int page) {
        if (!in(p)) return;
        var sec = mm.data.getConfigurationSection("ah");
        List<String> keys = sec == null ? List.of() : new ArrayList<>(sec.getKeys(false));
        Menu m = new Menu("Auction House (click yours to take back)", 6);
        for (int i = page * 45, slot = 0; i < keys.size() && slot < 45; i++, slot++) {
            String key = "ah." + keys.get(i);
            ItemStack item = mm.data.getItemStack(key + ".item");
            ItemStack icon = item.clone();
            ItemMeta meta = icon.getItemMeta();
            List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            lore.add(ChatColor.GOLD + "Price: " + mm.data.getLong(key + ".price"));
            meta.setLore(lore);
            icon.setItemMeta(meta);
            m.set(slot, icon, e -> {
                if (!in(p) || !mm.data.contains(key)) { auctions(p, 0); return; }
                UUID seller = UUID.fromString(mm.data.getString(key + ".seller"));
                long price = mm.data.getLong(key + ".price");
                if (!seller.equals(p.getUniqueId())) {
                    if (money(p.getUniqueId()) < price) { msg(p, "&cNot enough coins."); return; }
                    money(p.getUniqueId(), -price);
                    money(seller, price);
                }
                mm.data.set(key, null);
                mm.save();
                give(p, item.clone());
                auctions(p, 0);
            });
        }
        if (page > 0) m.set(45, item(Material.ARROW, "&ePrevious"), e -> auctions(p, page - 1));
        if (keys.size() > (page + 1) * 45) m.set(53, item(Material.ARROW, "&eNext"), e -> auctions(p, page + 1));
        m.open(p);
    }
}
