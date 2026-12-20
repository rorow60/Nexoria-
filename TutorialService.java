package dev.customcreations;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * First-connection quests ("tutorial"): do /ah sell, do /quete... Steps are in config.yml > tutorial.steps.
 * Step ids that the plugin can detect: ah_sell, quest, shop_buy, sell, trade.
 */
public final class TutorialService implements Listener {

    private record Step(String id, String title, String text, double reward) {}

    private final CustomCreationsPlugin plugin;
    private final Store store;
    private final List<Step> steps = new ArrayList<>();

    public TutorialService(CustomCreationsPlugin plugin) {
        this.plugin = plugin;
        this.store = new Store(plugin, "tutorial.yml");
        load();
    }

    public void load() {
        steps.clear();
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("tutorial.steps");
        if (s == null) return;
        for (String id : s.getKeys(false)) {
            ConfigurationSection c = s.getConfigurationSection(id);
            if (c == null) continue;
            steps.add(new Step(id, c.getString("title", id), c.getString("text", id), c.getDouble("reward", 0)));
        }
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("tutorial.enabled", true) && !steps.isEmpty();
    }

    private String path(Player p, String field) {
        return "players." + p.getUniqueId() + "." + field;
    }

    private List<String> done(Player p) {
        return store.yml().getStringList(path(p, "done"));
    }

    private Step next(Player p) {
        List<String> d = done(p);
        for (Step st : steps) if (!d.contains(st.id())) return st;
        return null;
    }

    /** Short text for the scoreboard placeholder %tutorial%. */
    public String current(Player p) {
        if (!enabled()) return "-";
        Step st = next(p);
        return st == null ? "Termine" : st.title();
    }

    public void complete(Player p, String stepId) {
        if (!enabled()) return;
        Step st = null;
        for (Step x : steps) if (x.id().equals(stepId)) st = x;
        if (st == null) return;
        List<String> d = new ArrayList<>(done(p));
        if (d.contains(stepId)) return;
        d.add(stepId);
        store.yml().set(path(p, "done"), d);
        store.save();
        if (st.reward() > 0) plugin.economy().add(p.getUniqueId(), st.reward());
        p.sendMessage(Gui.text("&a[OK] Etape terminee : &f" + st.title()
                + (st.reward() > 0 ? " &e(+" + plugin.economy().format(st.reward()) + ")" : "")));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        Step n = next(p);
        if (n != null) p.sendMessage(Gui.text("&eProchaine etape : &f" + n.text()));
        else p.sendMessage(Gui.text("&6Tutoriel termine, bon jeu sur " + plugin.getName() + " !"));
    }

    public void show(Player p) {
        if (!enabled()) {
            p.sendMessage(Gui.text("&7Le tutoriel est desactive."));
            return;
        }
        List<String> d = done(p);
        p.sendMessage(Gui.text("&6&l=== Premieres quetes ==="));
        int i = 1;
        for (Step st : steps) {
            boolean ok = d.contains(st.id());
            p.sendMessage(Gui.text((ok ? "&a[OK] " : "&e" + i + " &f- ") + "&f" + st.text()
                    + (st.reward() > 0 && !ok ? " &7(+" + plugin.economy().format(st.reward()) + ")" : "")));
            i++;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!enabled()) return;
        boolean first = !store.yml().getBoolean(path(p, "welcomed"), false);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            if (first) {
                store.yml().set(path(p, "welcomed"), true);
                store.save();
                giveStarterItems(p);
                p.sendMessage(Gui.text("&6&lBienvenue sur " + plugin.getName() + " !"));
                show(p);
                p.sendMessage(Gui.text("&7(/tutoriel pour revoir tes objectifs)"));
            } else if (next(p) != null) {
                p.sendMessage(Gui.text("&eObjectif : &f" + next(p).text() + " &7(/tutoriel)"));
            }
        }, 60L);
    }

    private void giveStarterItems(Player p) {
        for (String entry : plugin.getConfig().getStringList("tutorial.starter-items")) {
            String[] parts = entry.split(":");
            Material m = Material.matchMaterial(parts[0].trim());
            if (m == null) continue;
            int amount = 1;
            if (parts.length > 1) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(parts[1].trim())));
                } catch (NumberFormatException ignored) {
                }
            }
            Gui.give(p, new ItemStack(m, amount));
        }
    }
}
