package mm;

import java.util.*;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.*;

/** Themed chest GUI: every click is cancelled, so items can never be taken out of it. */
public class Menu implements InventoryHolder {
    private final Inventory inv;
    private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();
    private Material accent;
    Consumer<ItemStack> onOwnItem;

    Menu(String title, int rows) {
        inv = Bukkit.createInventory(this, rows * 9, MultiMode.color("&8&l\u00bb &1&l" + title));
        String t = title.toLowerCase();
        accent = t.contains("shop") || t.contains("bedwars") ? Material.RED_STAINED_GLASS_PANE
                : t.contains("pvp") || t.contains("duel") || t.contains("kit") || t.contains("challenge") ? Material.LIGHT_BLUE_STAINED_GLASS_PANE
                : t.contains("survival") || t.contains("economy") ? Material.LIME_STAINED_GLASS_PANE
                : t.contains("auction") ? Material.ORANGE_STAINED_GLASS_PANE : Material.PURPLE_STAINED_GLASS_PANE;
    }

    Menu theme(Material pane) { accent = pane; return this; }

    Menu set(int slot, ItemStack icon, Consumer<InventoryClickEvent> action) {
        inv.setItem(slot, icon);
        if (action != null) actions.put(slot, action); else actions.remove(slot);
        return this;
    }

    void open(Player p) {
        ItemStack edge = MultiMode.item(accent, " "), fill = MultiMode.item(Material.BLACK_STAINED_GLASS_PANE, " ");
        int rows = inv.getSize() / 9;
        for (int i = 0; i < inv.getSize(); i++) {
            boolean border = rows < 3 ? i % 9 == 0 || i % 9 == 8 : i < 9 || i >= inv.getSize() - 9 || i % 9 == 0 || i % 9 == 8;
            if (inv.getItem(i) == null) inv.setItem(i, border ? edge : fill);
        }
        p.openInventory(inv);
        p.playSound(p.getLocation(), "block.note_block.pling", 0.4f, 1.6f);
    }

    void click(InventoryClickEvent e) {
        e.setCancelled(true);
        if (e.getClickedInventory() == null) return;
        if (e.getClickedInventory().equals(inv)) {
            Consumer<InventoryClickEvent> a = actions.get(e.getSlot());
            if (a == null) return;
            if (e.getWhoClicked() instanceof Player p) p.playSound(p.getLocation(), "ui.button.click", 0.5f, 1);
            a.accept(e);
        } else if (onOwnItem != null && e.getCurrentItem() != null && !e.getCurrentItem().getType().isAir()) {
            onOwnItem.accept(e.getCurrentItem().clone());
        }
    }

    @Override public Inventory getInventory() { return inv; }
}
