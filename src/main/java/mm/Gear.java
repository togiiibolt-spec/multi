package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Original "Starforged" armour, tools and weapons. Powers work in survival only. */
public class Gear implements Listener {
    private static final String[] PIECES = {"helmet", "chestplate", "leggings", "boots", "sword", "axe", "pickaxe", "bow"};
    private final MultiMode mm;
    private final NamespacedKey tag;
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Set<Projectile> arrows = new HashSet<>();

    Gear(MultiMode mm) {
        this.mm = mm;
        tag = new NamespacedKey(mm, "gear");
        Bukkit.getScheduler().runTaskTimer(mm, this::tick, 20, 5);
    }

    private ItemStack piece(String id) {
        Material type = switch (id) {
            case "helmet" -> Material.LEATHER_HELMET;
            case "chestplate" -> Material.LEATHER_CHESTPLATE;
            case "leggings" -> Material.LEATHER_LEGGINGS;
            case "boots" -> Material.LEATHER_BOOTS;
            case "sword" -> Material.NETHERITE_SWORD;
            case "axe" -> Material.NETHERITE_AXE;
            case "pickaxe" -> Material.NETHERITE_PICKAXE;
            default -> Material.BOW;
        };
        String power = switch (id) {
            case "sword" -> "&bSneak + right click: Star Burst";
            case "axe" -> "&bSometimes calls a star strike on mobs";
            case "pickaxe" -> "&bFortune III and fast mining";
            case "bow" -> "&bArrows leave a comet trail";
            default -> "&bFull set: wings, speed, jump, no fall damage";
        };
        ItemStack i = item(type, "&3&lStarforged &f&l" + Character.toUpperCase(id.charAt(0)) + id.substring(1), "&8Legendary", power);
        ItemMeta m = i.getItemMeta();
        if (m instanceof LeatherArmorMeta l) l.setColor(Color.fromRGB(id.equals("chestplate") || id.equals("boots") ? 0x14285A : 0x0F6E7A));
        String[] enchants = switch (id) {
            case "sword" -> new String[]{"sharpness:6", "looting:3"};
            case "axe" -> new String[]{"sharpness:5", "efficiency:5"};
            case "pickaxe" -> new String[]{"efficiency:6", "fortune:3"};
            case "bow" -> new String[]{"power:6", "infinity:1"};
            default -> new String[]{"protection:5"};
        };
        for (String e : enchants) {
            String[] a = e.split(":");
            m.addEnchant(Enchantment.getByKey(NamespacedKey.minecraft(a[0])), Integer.parseInt(a[1]), true);
        }
        m.setUnbreakable(true);
        m.getPersistentDataContainer().set(tag, PersistentDataType.STRING, id);
        i.setItemMeta(m);
        return i;
    }

    private String id(ItemStack i) {
        return i == null || !i.hasItemMeta() ? null : i.getItemMeta().getPersistentDataContainer().get(tag, PersistentDataType.STRING);
    }

    /** /gear [give <player> [piece|all]] */
    void command(Player p, String[] a) {
        if (!p.hasPermission("multimode.admin")) { msg(p, "&cNo permission."); return; }
        Player to = a.length >= 2 && a[0].equalsIgnoreCase("give") ? Bukkit.getPlayerExact(a[1]) : a.length == 0 ? p : null;
        if (to == null || !mm.sv.in(to)) { msg(p, "&c/gear (menu) or /gear give <player> [piece|all]. The player must be in survival."); return; }
        if (a.length >= 2) {
            String what = a.length > 2 ? a[2].toLowerCase() : "all";
            if (!what.equals("all") && !Arrays.asList(PIECES).contains(what)) { msg(p, "&cPieces: " + String.join(", ", PIECES)); return; }
            for (String s : PIECES) if (what.equals("all") || what.equals(s)) give(to, piece(s));
            return;
        }
        Menu m = new Menu("Starforged Armoury", 4).theme(Material.CYAN_STAINED_GLASS_PANE);
        for (int n = 0; n < PIECES.length; n++) {
            String s = PIECES[n];
            m.set(n < 4 ? 10 + n * 2 : 19 + (n - 4) * 2, piece(s), e -> { if (mm.sv.in(p)) give(p, piece(s)); });
        }
        m.open(p);
    }

    private boolean fullSet(Player p) {
        for (ItemStack i : p.getInventory().getArmorContents()) if (id(i) == null) return false;
        return true;
    }

    private void effect(Player p, String key) {
        PotionEffectType t = PotionEffectType.getByKey(NamespacedKey.minecraft(key));
        if (t != null) p.addPotionEffect(new PotionEffect(t, 40, 0, true, false));
    }

    private void tick() {
        arrows.removeIf(a -> !a.isValid() || a.isOnGround() || a.getTicksLived() > 100);
        arrows.forEach(a -> a.getWorld().spawnParticle(Particle.END_ROD, a.getLocation(), 4, 0.05, 0.05, 0.05, 0.01));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!mm.sv.in(p) || p.getGameMode() == GameMode.SPECTATOR || !fullSet(p)) continue;
            effect(p, "speed");
            effect(p, "jump_boost");
            // crescent wings drawn behind the shoulders
            double yaw = Math.toRadians(p.getLocation().getYaw());
            double bx = Math.sin(yaw), bz = -Math.cos(yaw), sx = Math.cos(yaw), sz = Math.sin(yaw);
            for (int side = -1; side <= 1; side += 2)
                for (int k = 1; k <= 7; k++) {
                    double out = 0.18 * k, up = 1.2 + Math.sin(k / 7.0 * Math.PI) * 0.6 - k * 0.03;
                    Location l = p.getLocation().add(bx * 0.4 + sx * out * side, up, bz * 0.4 + sz * out * side);
                    p.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, l, 1, 0, 0, 0, 0);
                }
        }
    }

    @EventHandler public void burst(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if ((e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) || !p.isSneaking()
                || !mm.sv.in(p) || mm.sv.inLobby(p) || !"sword".equals(id(e.getItem()))) return;
        if (System.currentTimeMillis() - cooldown.getOrDefault(p.getUniqueId(), 0L) < 10_000) return;
        cooldown.put(p.getUniqueId(), System.currentTimeMillis());
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 120, 0.2, 0.2, 0.2, 0.35);
        p.playSound(p.getLocation(), "entity.firework_rocket.large_blast", 1, 1);
        for (Entity x : p.getNearbyEntities(5, 3, 5)) {
            if (!(x instanceof Monster mob) || mm.botType(x) != null) continue;
            mob.damage(8, p);
            var push = x.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (push.lengthSquared() > 0.01) x.setVelocity(push.normalize().multiply(1.1).setY(0.45));
        }
    }

    @EventHandler(ignoreCancelled = true) public void strike(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && e.getEntity() instanceof Monster && mm.sv.in(p)
                && "axe".equals(id(p.getInventory().getItemInMainHand())) && Math.random() < 0.2) {
            e.getEntity().getWorld().strikeLightningEffect(e.getEntity().getLocation());
            e.setDamage(e.getDamage() + 5);
        }
    }

    @EventHandler public void fall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player p && mm.sv.in(p) && fullSet(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void shoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player p && mm.sv.in(p) && "bow".equals(id(e.getBow())) && e.getProjectile() instanceof Projectile a) arrows.add(a);
    }
}
