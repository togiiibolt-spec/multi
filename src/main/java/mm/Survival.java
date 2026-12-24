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
    private boolean open;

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
        Bukkit.getScheduler().runTaskTimer(mm, this::animate, 30, 30);
    }

    private World world() {
        String n = mm.data.getString("sv.world");
        return n == null ? null : Bukkit.getWorld(n);
    }

    private boolean in(Player p) { return p.getWorld().equals(world()); }

    long money(UUID id) { return mm.data.getLong("money." + id); }
    private void money(UUID id, long add) { mm.data.set("money." + id, money(id) + add); mm.save(); }

    void enter(Player p) {
        if (world() == null || mm.pvp.busy(p)) return;
        Location last = loc(mm.data.getString("sv.last." + p.getUniqueId()));
        p.teleport(last != null && last.getWorld().equals(world()) ? last : world().getSpawnLocation());
    }

    // ---------- separate survival inventory ----------
    private File file(Player p) { return new File(mm.getDataFolder(), "profiles/" + p.getUniqueId() + ".yml"); }

    @EventHandler public void changedWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (e.getFrom().equals(world())) {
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
        } else if (in(p)) {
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
        } else return;
        p.saveData();
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR) public void teleport(PlayerTeleportEvent e) {
        if (e.getTo() != null && e.getFrom().getWorld().equals(world()) && !e.getTo().getWorld().equals(world())) {
            mm.data.set("sv.last." + e.getPlayer().getUniqueId(), loc(e.getFrom()));
            mm.save();
        }
    }

    @EventHandler public void death(PlayerDeathEvent e) { if (in(e.getEntity())) diedInSurvival.add(e.getEntity().getUniqueId()); }

    @EventHandler(priority = EventPriority.HIGH) public void respawn(PlayerRespawnEvent e) {
        if (!diedInSurvival.remove(e.getPlayer().getUniqueId()) || world() == null) return;
        if (!e.getRespawnLocation().getWorld().equals(world())) e.setRespawnLocation(world().getSpawnLocation());
    }

    @EventHandler public void portal(PlayerPortalEvent e) {
        if (e.getFrom().getWorld().equals(world())) e.setCancelled(true);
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
        if (!in(p)) { msg(p, "&cThat only works in the survival world."); return; }
        switch (cmd) {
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
            case "sethome" -> { mm.data.set("sv.home." + id, loc(p.getLocation())); mm.save(); msg(p, "Home set."); }
            case "home" -> {
                Location l = loc(mm.data.getString("sv.home." + id));
                if (l == null || !l.getWorld().equals(world())) msg(p, "&cUse /sethome first.");
                else p.teleport(l);
            }
            case "daily" -> {
                long left = mm.data.getLong("sv.daily." + id) + 86_400_000L - System.currentTimeMillis();
                if (left > 0) msg(p, "Come back in " + (left / 3_600_000 + 1) + "h.");
                else { mm.data.set("sv.daily." + id, System.currentTimeMillis()); money(id, 250); msg(p, "&a+250 coins"); }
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
            msg(p, "/sv set <world> | set shulker <animated|static> | set economybot | set sellprice <coins> | set botname <name> | set econame <name>");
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
                mm.spawnBot(Villager.class, p.getLocation(), "eco");
            }
            case "shulker" -> {
                if (!in(p)) { msg(p, "&cStand in the survival world."); return; }
                if (!rest.equalsIgnoreCase("animated") && !rest.equalsIgnoreCase("static")) { msg(p, "&canimated or static"); return; }
                Shulker s = mm.spawnBot(Shulker.class, p.getLocation().getBlock().getLocation().add(0.5, 0, 0.5), "shulker");
                if (rest.equalsIgnoreCase("animated")) s.addScoreboardTag("mm_animated");
            }
            default -> {
                if (world() != null) { msg(p, "&cA survival world already exists."); return; }
                if (!mm.isLobby(p.getWorld())) { msg(p, "&cRun /mm setlobby first, then use this in the lobby."); return; }
                if (mm.badWorldName(p, what)) return;
                Location at = p.getLocation();
                msg(p, "Generating world, the server may pause...");
                new WorldCreator(what).createWorld();
                mm.data.set("sv.world", what);
                mm.save();
                mm.spawnBot(Villager.class, at, "svjoin");
                msg(p, "&aSurvival world and lobby bot created.");
            }
        }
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

    private void buy(Player p, Shop.Entry e) {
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

    // ---------- reward shulker (all shulkers share one reward list) ----------
    @SuppressWarnings("unchecked")
    private List<ItemStack> rewards() { return new ArrayList<>((List<ItemStack>) (List<?>) mm.data.getList("sv.crate.items", new ArrayList<>())); }

    void editCrate(Player p) {
        List<ItemStack> items = rewards();
        Menu m = new Menu("Shulker: click your item to add", 6);
        for (int i = 0; i < Math.min(45, items.size()); i++) {
            int n = i;
            m.set(i, items.get(i), e -> { items.remove(n); mm.data.set("sv.crate.items", items); mm.save(); editCrate(p); });
        }
        m.set(49, item(Material.CLOCK, "&eCooldown: " + mm.data.getInt("sv.crate.hours", 24) + "h", "&7Click to change. Click a reward to remove it."),
                e -> mm.ask(p, "Cooldown in hours?", t -> {
                    mm.data.set("sv.crate.hours", (int) Math.max(1, Math.min(8760, number(t))));
                    mm.save();
                    editCrate(p);
                }));
        m.onOwnItem = s -> {
            if (items.size() >= 45) return;
            items.add(s); mm.data.set("sv.crate.items", items); mm.save(); editCrate(p);
        };
        m.open(p);
    }

    void openCrate(Player p) {
        if (!in(p)) return;
        List<ItemStack> items = rewards();
        if (items.isEmpty()) { msg(p, "This shulker is empty."); return; }
        String key = "sv.crate.used." + p.getUniqueId();
        long left = mm.data.getLong(key) + mm.data.getInt("sv.crate.hours", 24) * 3_600_000L - System.currentTimeMillis();
        if (left > 0) { msg(p, "Come back in " + (left / 60_000 + 1) + " minutes."); return; }
        mm.data.set(key, System.currentTimeMillis());
        mm.save();
        give(p, items.get(new Random().nextInt(items.size())).clone());
        p.playSound(p.getLocation(), "block.shulker_box.open", 1, 1);
        msg(p, "&dYou got a reward!");
    }

    private void animate() {
        if (world() == null || world().getPlayers().isEmpty()) return;
        open = !open;
        for (Shulker s : world().getEntitiesByClass(Shulker.class)) {
            if (!"shulker".equals(mm.botType(s)) || !s.getScoreboardTags().contains("mm_animated")) continue;
            try { s.setPeek(open ? 1f : 0f); } catch (NoSuchMethodError ignored) { } // old servers: particles only
            world().spawnParticle(Particle.END_ROD, s.getLocation().add(0, 1.2, 0), 8, 0.4, 0.3, 0.4, 0.01);
        }
    }
}
