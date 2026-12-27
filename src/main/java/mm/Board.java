package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.*;

/** Sidebar scoreboard. Line text lives in team prefixes so it updates without flicker. */
public class Board {
    private final MultiMode mm;

    Board(MultiMode mm) {
        this.mm = mm;
        Bukkit.getScheduler().runTaskTimer(mm, () -> Bukkit.getOnlinePlayers().forEach(this::update), 20, 20);
    }

    void toggle(Player p) {
        String key = "board.off." + p.getUniqueId();
        boolean off = !mm.data.getBoolean(key);
        mm.data.set(key, off);
        mm.save();
        if (off) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        msg(p, "Scoreboard " + (off ? "hidden." : "shown."));
    }

    @SuppressWarnings("deprecation")
    private void update(Player p) {
        UUID id = p.getUniqueId();
        if (mm.data.getBoolean("board.off." + id)) return;
        Scoreboard b = p.getScoreboard();
        Objective o = b.getObjective("mm");
        if (o == null) {
            b = Bukkit.getScoreboardManager().getNewScoreboard();
            o = b.registerNewObjective("mm", "dummy", "MM");
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            p.setScoreboard(b);
        }
        o.setDisplayName(color(mm.data.getString("board.title", "&b&lMULTIMODE")));
        List<String> lines = new ArrayList<>();
        lines.add("");
        lines.add("&f" + p.getName());
        lines.add("&7Coins: &6" + mm.sv.money(id));
        List<String> game = mm.bw.board(p);
        if (game != null) lines.addAll(game);
        else {
            lines.add("&7Kills: &a" + mm.pvp.stat(id, "kills"));
            lines.add("&7Deaths: &c" + mm.pvp.stat(id, "deaths"));
            lines.add("&7Duel wins: &e" + mm.pvp.stat(id, "wins"));
            lines.add("&7BedWars wins: &e" + mm.pvp.stat(id, "bwwins"));
        }
        lines.add(" ");
        lines.add("&7Online: &f" + Bukkit.getOnlinePlayers().size());
        ChatColor[] unique = ChatColor.values();
        for (int i = 0; i < 15; i++) {
            String entry = unique[i].toString() + ChatColor.RESET;
            Team t = b.getTeam("l" + i);
            if (i >= lines.size()) {
                b.resetScores(entry);
                continue;
            }
            if (t == null) { t = b.registerNewTeam("l" + i); t.addEntry(entry); }
            t.setPrefix(color(lines.get(i)));
            o.getScore(entry).setScore(lines.size() - i);
        }
    }
}
