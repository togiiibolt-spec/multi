package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.util.Vector;

public class BedWars implements Listener {
    private static final String[] TEAMS = {"red", "blue", "green", "yellow"};
    private static final Color[] COLORS = {Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW};
    private static final String[] CHAT = {"&c", "&9", "&a", "&e"};
    private static final Map<String, Integer> GEN_SECONDS = Map.of("iron", 1, "gold", 6, "diamond", 30, "emerald", 45);
    private static final Map<String, Material> GEN_ITEM = Map.of("iron", Material.IRON_INGOT, "gold", Material.GOLD_INGOT,
            "diamond", Material.DIAMOND, "emerald", Material.EMERALD);

    private final MultiMode mm;
    final Shop shop;
    private final Set<UUID> players = new LinkedHashSet<>();
    private final Map<UUID, Integer> team = new HashMap<>();
    private final Set<UUID> out = new HashSet<>(), respawning = new HashSet<>();
    private final Set<Location> placed = new HashSet<>();
    private final Map<Location, BlockData> brokenBeds = new HashMap<>();
    private final boolean[] bedAlive = new boolean[4];
    private boolean running;
    private int countdown = -1, seconds, gameId;

    BedWars(MultiMode mm) {
        this.mm = mm;
        shop = new Shop(mm, "bw.shop", false);
        if (!mm.data.contains("bw.shop")) defaults();
        Bukkit.getScheduler().runTaskTimer(mm, this::tick, 20, 20);
    }

    private void defaults() {
        String i = "IRON_INGOT", g = "GOLD_INGOT", e = "EMERALD";
        shop.add(Material.WHITE_WOOL, 16, i, 4);
        shop.add(Material.OAK_PLANKS, 16, g, 4);
        shop.add(Material.END_STONE, 12, i, 24);
        shop.add(Material.STONE_SWORD, 1, i, 10);
        shop.add(Material.IRON_SWORD, 1, g, 7);
        shop.add(Material.DIAMOND_SWORD, 1, e, 4);
        shop.add(Material.WOODEN_PICKAXE, 1, i, 10);
        shop.add(Material.IRON_PICKAXE, 1, g, 6);
        shop.add(Material.SHEARS, 1, i, 20);
        shop.add(Material.BOW, 1, g, 12);
        shop.add(Material.ARROW, 8, g, 2);
        shop.add(Material.GOLDEN_APPLE, 1, g, 3);
        shop.add(Material.TNT, 1, g, 4);
        shop.add(Material.FIRE_CHARGE, 1, i, 40);
        shop.add(Material.ENDER_PEARL, 1, e, 4);
        shop.add(Material.IRON_BOOTS, 1, g, 12);
        shop.add(Material.IRON_LEGGINGS, 1, g, 12);
        shop.add(Material.DIAMOND_BOOTS, 1, e, 6);
        shop.add(Material.DIAMOND_LEGGINGS, 1, e, 6);
        shop.store();
    }

    private World world() {
        String n = mm.data.getString("bw.world");
        return n == null ? null : Bukkit.getWorld(n);
    }

    private boolean inWorld(World w) { return w.equals(world()); }

    // ---------- admin ----------
    void command(Player p, String[] a) {
        if (a.length == 1 && a[0].equalsIgnoreCase("leave")) { leave(p, true); return; }
        if (!p.hasPermission("multimode.admin")) { msg(p, "/bw leave"); return; }
        if (a.length == 1 && a[0].equalsIgnoreCase("start")) {
            if (players.size() >= 2 && !running) start(); else msg(p, "&cNeed 2+ waiting players.");
            return;
        }
        if (a.length == 1 && a[0].equalsIgnoreCase("edit") && world() != null) {
            p.teleport(loc(mm.data.getString("bw.wait")));
            p.setGameMode(GameMode.CREATIVE);
            p.setAllowFlight(true);
            return;
        }
        if (a.length < 2 || !a[0].equalsIgnoreCase("set")) {
            msg(p, "/bw set <world> | set shopbot | set wait | set spawn <color> | set bed <color> | set gen <iron|gold|diamond|emerald> | set removegen | set botname <name> | set shopname <name> | edit | start | leave");
            return;
        }
        String what = a[1].toLowerCase();
        String rest = String.join(" ", Arrays.copyOfRange(a, 2, a.length));
        if (what.equals("botname")) { mm.rename("bwjoin", rest); return; }
        if (what.equals("shopname")) { mm.rename("bwshop", rest); return; }
        if (!List.of("shopbot", "wait", "spawn", "bed", "gen", "removegen").contains(what)) { create(p, what); return; }
        if (world() == null || !inWorld(p.getWorld())) { msg(p, "&cDo this inside the BedWars world (/bw edit)."); return; }
        if (running) { msg(p, "&cWait until the game ends."); return; }
        int t = Arrays.asList(TEAMS).indexOf(rest.toLowerCase());
        switch (what) {
            case "shopbot" -> mm.spawnBot(p.getLocation(), "bwshop", p.getName());
            case "wait" -> mm.data.set("bw.wait", loc(p.getLocation()));
            case "spawn" -> {
                if (t < 0) { msg(p, "&cred, blue, green or yellow"); return; }
                mm.data.set("bw.spawn." + t, loc(p.getLocation()));
            }
            case "bed" -> {
                Block b = p.getTargetBlockExact(5);
                if (t < 0 || b == null || !(b.getBlockData() instanceof Bed)) { msg(p, "&cLook at a bed: /bw set bed <color>"); return; }
                mm.data.set("bw.bed." + t, loc(b.getLocation()));
            }
            case "gen" -> {
                if (!GEN_ITEM.containsKey(rest.toLowerCase())) { msg(p, "&ciron, gold, diamond or emerald"); return; }
                addGen(rest.toLowerCase(), p.getLocation());
            }
            default -> {
                List<String> gens = mm.data.getStringList("bw.gens");
                gens.removeIf(s -> loc(s.substring(s.indexOf(';') + 1)).distanceSquared(p.getLocation()) < 9);
                mm.data.set("bw.gens", gens);
            }
        }
        mm.save();
        msg(p, "&aSaved.");
    }

    private void addGen(String type, Location l) {
        List<String> gens = mm.data.getStringList("bw.gens");
        gens.add(type + ";" + loc(l));
        mm.data.set("bw.gens", gens);
    }

    /** Creates a void world with a playable 4 team arena, and the join bot where the owner stands. */
    private void create(Player p, String name) {
        if (world() != null) { msg(p, "&cA BedWars world already exists: " + world().getName()); return; }
        if (!mm.isLobby(p.getWorld())) { msg(p, "&cRun /mm setlobby first, then use this in the lobby."); return; }
        if (mm.badWorldName(p, name)) return;
        Location botAt = p.getLocation();
        World w = voidWorld(name);
        rule(w, "doDaylightCycle", "advance_time");
        rule(w, "doMobSpawning", "spawn_mobs");
        rule(w, "doWeatherCycle", "advance_weather");
        mm.data.set("bw.world", name);
        platform(w, 0, 100, 0, 7, Material.QUARTZ_BLOCK);
        mm.data.set("bw.wait", loc(new Location(w, 0.5, 101, 0.5)));
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int t = 0; t < 4; t++) {
            int dx = dirs[t][0], dz = dirs[t][1], x = dx * 45, z = dz * 45;
            platform(w, x, 70, z, 6, Material.SANDSTONE);
            Location spawn = new Location(w, x + 0.5, 71, z + 0.5);
            spawn.setDirection(new Vector(-dx, 0, -dz));
            mm.data.set("bw.spawn." + t, loc(spawn));
            BlockFace face = dx == 1 ? BlockFace.WEST : dx == -1 ? BlockFace.EAST : dz == 1 ? BlockFace.NORTH : BlockFace.SOUTH;
            Block foot = w.getBlockAt(x - dx * 3, 71, z - dz * 3);
            Material bed = Material.valueOf(TEAMS[t].toUpperCase() + "_BED");
            for (Bed.Part part : Bed.Part.values()) {
                Bed d = (Bed) bed.createBlockData();
                d.setFacing(face);
                d.setPart(part);
                (part == Bed.Part.HEAD ? foot.getRelative(face) : foot).setBlockData(d, false);
            }
            mm.data.set("bw.bed." + t, loc(foot.getLocation()));
            addGen("iron", spawn.clone().add(dx * 4, 0, dz * 4));
            addGen("gold", spawn.clone().add(dx * 4, 0, dz * 4));
            mm.spawnBot(spawn.clone().add(dz * 4, 0, dx * 4), "bwshop", "Steve");
        }
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1}) {
                platform(w, sx * 24, 70, sz * 24, 3, Material.STONE_BRICKS);
                addGen("diamond", new Location(w, sx * 24 + 0.5, 71, sz * 24 + 0.5));
            }
        platform(w, 0, 70, 0, 8, Material.END_STONE_BRICKS);
        addGen("emerald", new Location(w, -3.5, 71, 0.5));
        addGen("emerald", new Location(w, 4.5, 71, 0.5));
        w.setSpawnLocation(0, 101, 0);
        mm.spawnBot(botAt, "bwjoin", p.getName());
        mm.save();
        msg(p, "&aBedWars world '" + name + "' and join bot created.");
    }

    /** Turns a game rule off under whichever name this server version uses. */
    @SuppressWarnings("unchecked")
    private void rule(World w, String oldName, String newName) {
        for (String n : new String[]{oldName, newName}) {
            try {
                GameRule<Boolean> r = (GameRule<Boolean>) GameRule.getByName(n);
                if (r != null) { w.setGameRule(r, false); return; }
            } catch (RuntimeException | LinkageError ignored) { }
        }
    }

    private void platform(World w, int x, int y, int z, int r, Material m) {
        for (int i = -r; i <= r; i++)
            for (int k = -r; k <= r; k++) w.getBlockAt(x + i, y, z + k).setType(m, false);
    }

    // ---------- game flow ----------
    void join(Player p) {
        if (world() == null || players.contains(p.getUniqueId())) return;
        if (running) { msg(p, "&cA game is running, try again soon."); return; }
        if (players.size() >= 16 || mm.pvp.busy(p)) { msg(p, "&cYou can't join right now."); return; }
        players.add(p.getUniqueId());
        p.teleport(loc(mm.data.getString("bw.wait")));
        p.getInventory().clear();
        heal(p);
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().setItem(8, item(Material.RED_BED, "&cLeave (right click)"));
        all("&e" + p.getName() + " joined (" + players.size() + "/16)");
    }

    void leave(Player p, boolean toLobby) {
        UUID id = p.getUniqueId();
        if (!players.remove(id)) return;
        team.remove(id); out.remove(id); respawning.remove(id);
        p.getInventory().clear();
        p.setGameMode(GameMode.ADVENTURE);
        if (toLobby && mm.lobby() != null) { p.teleport(mm.lobby()); mm.pvp.hubItems(p); }
        all("&e" + p.getName() + " left.");
        checkWin();
    }

    private List<Player> online() {
        return players.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
    }

    private void all(String m) { online().forEach(p -> msg(p, m)); }

    private void tick() {
        if (world() == null) return;
        if (!running) {
            if (players.size() < 2) { countdown = -1; return; }
            if (countdown < 0) countdown = 20;
            if (countdown % 5 == 0 || countdown <= 3) all("Starting in &f" + countdown);
            if (countdown-- <= 0) start();
            return;
        }
        seconds++;
        for (String s : mm.data.getStringList("bw.gens")) {
            String[] a = s.split(";");
            if (seconds % GEN_SECONDS.get(a[0]) != 0) continue;
            Location l = loc(a[1]);
            Material m = GEN_ITEM.get(a[0]);
            int lying = world().getNearbyEntities(l, 2, 2, 2).stream()
                    .filter(e -> e instanceof Item i && i.getItemStack().getType() == m)
                    .mapToInt(e -> ((Item) e).getItemStack().getAmount()).sum();
            if (lying < (a[0].equals("iron") ? 48 : a[0].equals("gold") ? 16 : 4))
                world().dropItem(l, new ItemStack(m)).setVelocity(new Vector());
        }
    }

    private void start() {
        running = true; countdown = -1; seconds = 0; gameId++;
        restore();
        Arrays.fill(bedAlive, false);
        int n = 0;
        for (Player p : online()) {
            int t = n++ % 4;
            team.put(p.getUniqueId(), t);
            bedAlive[t] = true;
            p.getInventory().clear();
            spawn(p);
            msg(p, "You are on " + CHAT[t] + TEAMS[t] + "&7. Protect your bed!");
        }
    }

    private void spawn(Player p) {
        int t = team.get(p.getUniqueId());
        heal(p);
        p.teleport(loc(mm.data.getString("bw.spawn." + t)));
        p.setGameMode(GameMode.SURVIVAL);
        var inv = p.getInventory();
        if (inv.getHelmet() == null) inv.setHelmet(leather(Material.LEATHER_HELMET, t));
        if (inv.getChestplate() == null) inv.setChestplate(leather(Material.LEATHER_CHESTPLATE, t));
        if (inv.getLeggings() == null) inv.setLeggings(leather(Material.LEATHER_LEGGINGS, t));
        if (inv.getBoots() == null) inv.setBoots(leather(Material.LEATHER_BOOTS, t));
        inv.addItem(new ItemStack(Material.WOODEN_SWORD));
    }

    private ItemStack leather(Material m, int t) {
        ItemStack i = new ItemStack(m);
        LeatherArmorMeta meta = (LeatherArmorMeta) i.getItemMeta();
        meta.setColor(COLORS[t]);
        i.setItemMeta(meta);
        return i;
    }

    void openShop(Player p) {
        if (playing(p)) shop.open(p, this::buy);
    }

    private void buy(Player p, Shop.Entry e) {
        if (!playing(p) || respawning.contains(p.getUniqueId())) return;
        Material cur = Material.valueOf(e.currency);
        var inv = p.getInventory();
        if (!inv.containsAtLeast(new ItemStack(cur), e.price)) { msg(p, "&cNot enough " + pretty(cur) + "."); return; }
        inv.removeItem(new ItemStack(cur, e.price));
        ItemStack got = e.item.clone();
        String n = got.getType().name();
        if (n.endsWith("_WOOL")) got.setType(Material.valueOf(TEAMS[team.get(p.getUniqueId())].toUpperCase() + "_WOOL"));
        if (n.endsWith("_HELMET")) inv.setHelmet(got);
        else if (n.endsWith("_CHESTPLATE")) inv.setChestplate(got);
        else if (n.endsWith("_LEGGINGS")) inv.setLeggings(got);
        else if (n.endsWith("_BOOTS")) inv.setBoots(got);
        else give(p, got);
    }

    private void die(Player p, Player killer) {
        UUID id = p.getUniqueId();
        if (respawning.contains(id) || out.contains(id)) return;
        for (Material m : GEN_ITEM.values())
            for (ItemStack s : p.getInventory().all(m).values()) if (killer != null && killer != p) give(killer, s.clone());
        ItemStack[] armor = p.getInventory().getArmorContents();
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setArmorContents(armor);
        heal(p);
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(loc(mm.data.getString("bw.wait")));
        boolean bed = bedAlive[team.get(id)];
        all(CHAT[team.get(id)] + p.getName() + " &7died" + (killer != null ? " to " + killer.getName() : "") + (bed ? "." : " &c&lFINAL KILL"));
        if (!bed) { out.add(id); checkWin(); return; }
        respawning.add(id);
        int game = gameId;
        Bukkit.getScheduler().runTaskLater(mm, () -> {
            if (running && game == gameId && respawning.remove(id) && p.isOnline()) spawn(p);
        }, 100);
    }

    private void checkWin() {
        if (!running) return;
        Set<Integer> alive = new HashSet<>();
        for (UUID id : players) if (!out.contains(id)) alive.add(team.get(id));
        if (alive.size() > 1) return;
        for (int t : alive) Bukkit.broadcastMessage(color(CHAT[t] + "Team " + TEAMS[t] + " won BedWars!"));
        for (UUID id : players)
            if (alive.contains(team.get(id))) mm.data.set("stats." + id + ".bwwins", mm.data.getInt("stats." + id + ".bwwins") + 1);
        mm.save();
        end();
    }

    private void end() {
        running = false; gameId++;
        List<Player> list = online();
        players.clear(); team.clear(); out.clear(); respawning.clear();
        for (Player p : list) {
            p.closeInventory();
            p.getInventory().clear();
            p.getInventory().setArmorContents(null);
            heal(p);
            p.setGameMode(GameMode.ADVENTURE);
            if (mm.lobby() != null) { p.teleport(mm.lobby()); mm.pvp.hubItems(p); }
        }
        restore();
    }

    private void restore() {
        placed.forEach(l -> l.getBlock().setType(Material.AIR, false));
        placed.clear();
        brokenBeds.forEach((l, d) -> l.getBlock().setBlockData(d, false));
        brokenBeds.clear();
        if (world() != null) world().getEntities().stream()
                .filter(e -> e instanceof Item || e instanceof TNTPrimed).forEach(Entity::remove);
    }

    void shutdown() { end(); }

    /** Extra scoreboard lines while waiting or playing. */
    List<String> board(Player p) {
        if (!players.contains(p.getUniqueId())) return null;
        List<String> l = new ArrayList<>();
        if (!running) {
            l.add("&7Waiting: &f" + players.size() + "/16");
            l.add(countdown < 0 ? "&7Need 2 players" : "&7Starts in: &a" + countdown);
            return l;
        }
        for (int t = 0; t < 4; t++) {
            if (!team.containsValue(t)) continue;
            int team_ = t;
            long alive = team.entrySet().stream().filter(x -> x.getValue() == team_ && !out.contains(x.getKey())).count();
            l.add(CHAT[t] + TEAMS[t] + " &7" + (bedAlive[t] ? "bed \u2714" : alive > 0 ? String.valueOf(alive) + " left" : "\u2718"));
        }
        return l;
    }

    // ---------- events ----------
    private boolean playing(Player p) { return running && team.containsKey(p.getUniqueId()) && !out.contains(p.getUniqueId()); }

    private boolean editing(Player p) {
        return !running && p.getGameMode() == GameMode.CREATIVE && p.hasPermission("multimode.admin") && !players.contains(p.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true) public void place(BlockPlaceEvent e) {
        if (!inWorld(e.getBlock().getWorld())) return;
        Player p = e.getPlayer();
        if (editing(p)) return;
        if (!playing(p) || e.getBlock().getY() > 130) { e.setCancelled(true); return; }
        if (e.getBlock().getType() == Material.TNT) {
            e.getBlock().setType(Material.AIR);
            e.getBlock().getWorld().spawn(e.getBlock().getLocation().add(0.5, 0, 0.5), TNTPrimed.class).setFuseTicks(60);
        } else placed.add(e.getBlock().getLocation());
    }

    @EventHandler(ignoreCancelled = true) public void broken(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!inWorld(b.getWorld())) return;
        Player p = e.getPlayer();
        if (editing(p)) return;
        if (!playing(p)) { e.setCancelled(true); return; }
        if (placed.remove(b.getLocation())) return;
        e.setCancelled(true);
        if (!(b.getBlockData() instanceof Bed bed)) return;
        Block other = b.getRelative(bed.getPart() == Bed.Part.HEAD ? bed.getFacing().getOppositeFace() : bed.getFacing());
        for (int t = 0; t < 4; t++) {
            Location l = loc(mm.data.getString("bw.bed." + t));
            if (l == null || !(l.getBlock().equals(b) || l.getBlock().equals(other))) continue;
            if (t == team.get(p.getUniqueId())) { msg(p, "&cThat's your own bed!"); return; }
            for (Block half : new Block[]{b, other}) brokenBeds.put(half.getLocation(), half.getBlockData().clone());
            for (Block half : new Block[]{b, other}) half.setType(Material.AIR, false);
            bedAlive[t] = false;
            all(CHAT[t] + TEAMS[t] + " bed &7was destroyed by " + p.getName() + "!");
        }
    }

    @EventHandler public void explode(EntityExplodeEvent e) {
        if (inWorld(e.getEntity().getWorld())) e.blockList().removeIf(b -> !placed.contains(b.getLocation()));
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH) public void damage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !inWorld(p.getWorld()) || !players.contains(p.getUniqueId())) return;
        if (!playing(p) || respawning.contains(p.getUniqueId())) { e.setCancelled(true); return; }
        Player killer = null;
        if (e instanceof EntityDamageByEntityEvent by) {
            if (by.getDamager() instanceof Player d) killer = d;
            else if (by.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player d) killer = d;
        }
        if (killer != null && killer != p && Objects.equals(team.get(killer.getUniqueId()), team.get(p.getUniqueId()))) { e.setCancelled(true); return; }
        if (e.getFinalDamage() >= p.getHealth()) { e.setCancelled(true); die(p, killer != null ? killer : p.getKiller()); }
    }

    @EventHandler public void move(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (e.getTo() == null || e.getTo().getY() > 40 || !inWorld(p.getWorld()) || !players.contains(p.getUniqueId())) return;
        if (playing(p) && !respawning.contains(p.getUniqueId())) die(p, p.getKiller());
        else if (!running) p.teleport(loc(mm.data.getString("bw.wait")));
    }

    @EventHandler public void use(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!inWorld(p.getWorld()) || !players.contains(p.getUniqueId()) || e.getItem() == null || !e.getAction().name().startsWith("RIGHT")) return;
        if (!running && e.getItem().getType() == Material.RED_BED) { e.setCancelled(true); leave(p, true); }
        else if (playing(p) && e.getItem().getType() == Material.FIRE_CHARGE) {
            e.setCancelled(true);
            e.getItem().setAmount(e.getItem().getAmount() - 1);
            p.launchProjectile(Fireball.class).setYield(2);
        }
    }

    @EventHandler public void drop(PlayerDropItemEvent e) { if (!running && players.contains(e.getPlayer().getUniqueId())) e.setCancelled(true); }
    @EventHandler public void click(InventoryClickEvent e) { if (!running && players.contains(e.getWhoClicked().getUniqueId())) e.setCancelled(true); }
    @EventHandler public void sleep(PlayerBedEnterEvent e) { if (inWorld(e.getBed().getWorld())) e.setCancelled(true); }
    @EventHandler public void craft(CraftItemEvent e) { if (inWorld(e.getWhoClicked().getWorld())) e.setCancelled(true); }
    @EventHandler public void quit(PlayerQuitEvent e) { leave(e.getPlayer(), false); }
}
