package mm;

import java.util.*;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.*;

/** Chest GUI: every click is cancelled, so items can never be taken out of it. */
public class Menu implements InventoryHolder {
    private final Inventory inv;
    private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();
    Consumer<ItemStack> onOwnItem;

    Menu(String title, int rows) { inv = Bukkit.createInventory(this, rows * 9, title); }

    Menu set(int slot, ItemStack icon, Consumer<InventoryClickEvent> action) {
        inv.setItem(slot, icon);
        if (action != null) actions.put(slot, action);
        return this;
    }

    void open(Player p) { p.openInventory(inv); }

    void click(InventoryClickEvent e) {
        e.setCancelled(true);
        if (e.getClickedInventory() == null) return;
        if (e.getClickedInventory().equals(inv)) {
            Consumer<InventoryClickEvent> a = actions.get(e.getSlot());
            if (a != null) a.accept(e);
        } else if (onOwnItem != null && e.getCurrentItem() != null && !e.getCurrentItem().getType().isAir()) {
            onOwnItem.accept(e.getCurrentItem().clone());
        }
    }

    @Override public Inventory getInventory() { return inv; }
}
