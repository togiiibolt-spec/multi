package mm;

import static mm.MultiMode.*;
import java.util.*;
import java.util.function.BiConsumer;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Editable shop. Currency is "coins" (survival) or a resource such as IRON_INGOT (BedWars). */
public class Shop {
    static final class Entry {
        final ItemStack item; String currency; int price;
        Entry(ItemStack i, String c, int p) { item = i; currency = c; price = p; }
    }

    private final MultiMode mm;
    private final String key;
    private final boolean coins;
    final List<Entry> entries = new ArrayList<>();

    Shop(MultiMode mm, String key, boolean coins) {
        this.mm = mm; this.key = key; this.coins = coins;
        for (Map<?, ?> m : mm.data.getMapList(key))
            entries.add(new Entry((ItemStack) m.get("item"), (String) m.get("currency"), (Integer) m.get("price")));
    }

    void add(Material m, int amount, String currency, int price) {
        entries.add(new Entry(new ItemStack(m, amount), currency, price));
    }

    void store() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Entry e : entries) out.add(Map.of("item", e.item, "currency", e.currency, "price", e.price));
        mm.data.set(key, out);
        mm.save();
    }

    private ItemStack icon(Entry e, String... extra) {
        ItemStack i = e.item.clone();
        ItemMeta m = i.getItemMeta();
        List<String> lore = new ArrayList<>();
        lore.add(ChatColor.YELLOW + "Cost: " + e.price + " " + (e.currency.equals("coins") ? "coins" : pretty(Material.valueOf(e.currency))));
        for (String s : extra) lore.add(ChatColor.GRAY + s);
        m.setLore(lore);
        i.setItemMeta(m);
        return i;
    }

    void open(Player p, BiConsumer<Player, Entry> buy) {
        Menu menu = new Menu("Shop", 6);
        for (int n = 0; n < Math.min(54, entries.size()); n++) {
            Entry e = entries.get(n);
            menu.set(n, icon(e), ev -> buy.accept(p, e));
        }
        menu.open(p);
    }

    void edit(Player p) {
        Menu menu = new Menu("Shop editor: click your item to add", 6);
        for (int n = 0; n < Math.min(54, entries.size()); n++) {
            Entry e = entries.get(n);
            menu.set(n, icon(e, "Left click: change cost", "Right click: remove"), ev -> {
                if (ev.isRightClick()) { entries.remove(e); store(); edit(p); }
                else askPrice(p, (cur, price) -> { e.currency = cur; e.price = price; store(); edit(p); });
            });
        }
        menu.onOwnItem = stack -> {
            if (entries.size() >= 54) { msg(p, "&cShop is full."); return; }
            askPrice(p, (cur, price) -> { entries.add(new Entry(stack, cur, price)); store(); edit(p); });
        };
        menu.open(p);
    }

    private void askPrice(Player p, BiConsumer<String, Integer> done) {
        mm.ask(p, coins ? "Price in coins, e.g. &f50" : "Cost, e.g. &f4 iron &7(iron/gold/diamond/emerald)", text -> {
            String[] a = text.toLowerCase().split(" ");
            try {
                int price = Integer.parseInt(a[0]);
                if (price < 1) throw new NumberFormatException();
                String cur = "coins";
                if (!coins) cur = switch (a[1]) {
                    case "iron" -> "IRON_INGOT";
                    case "gold" -> "GOLD_INGOT";
                    case "diamond" -> "DIAMOND";
                    case "emerald" -> "EMERALD";
                    default -> throw new NumberFormatException();
                };
                done.accept(cur, price);
            } catch (RuntimeException ex) { msg(p, "&cInvalid price."); edit(p); }
        });
    }
}
