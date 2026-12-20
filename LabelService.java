package dev.customcreations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /etiquette : floating text everyone can read, placed in the air where you look.
 * - several lines with | (example: /etiquette &6Bienvenue | &7sur Nexoria)
 * - "text block" item: /etiquette item <texte> gives an item that places the label when right-clicked.
 * Uses invisible armor stands with a visible name (the only floating text Geyser shows to Bedrock players).
 */
public final class LabelService implements Listener {

    private static final double LINE_HEIGHT = 0.26;

    private final CustomCreationsPlugin plugin;
    private final NamespacedKey labelKey = CustomCreationsPlugin.key("label");
    private final NamespacedKey textKey = CustomCreationsPlugin.key("label_text");
    private final NamespacedKey ownerKey = CustomCreationsPlugin.key("label_owner");
    private final NamespacedKey groupKey = CustomCreationsPlugin.key("label_group");
    private final NamespacedKey itemKey = CustomCreationsPlugin.key("label_item");

    public LabelService(CustomCreationsPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean isLabel(Entity e) {
        return e instanceof ArmorStand && e.getPersistentDataContainer().has(labelKey, PersistentDataType.BYTE);
    }

    private static Component parse(String text) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(text);
    }

    private boolean isAdmin(Player p) {
        return p.hasPermission("customcreations.admin");
    }

    private boolean canCreate(Player p) {
        return p.hasPermission("customcreations.label") || isAdmin(p)
                || plugin.getConfig().getBoolean("labels.allow-all-players", false);
    }

    private boolean canEdit(Player p, ArmorStand s) {
        if (isAdmin(p)) return true;
        String owner = s.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        return owner != null && owner.equals(p.getUniqueId().toString());
    }

    // ------------------------------------------------------------------ command

    public void handle(Player p, String[] args) {
        if (args.length == 0) {
            p.sendMessage(Gui.text("&e/etiquette <texte> &7: ecrit en l'air ou tu regardes (couleurs avec &, plusieurs lignes avec |)"));
            p.sendMessage(Gui.text("&e/etiquette item <texte> &7: te donne un objet qui pose l'etiquette au clic droit"));
            p.sendMessage(Gui.text("&e/etiquette modifier <texte> &7: change l'etiquette la plus proche"));
            p.sendMessage(Gui.text("&e/etiquette supprimer &7: supprime l'etiquette la plus proche"));
            p.sendMessage(Gui.text("&e/etiquette liste &7: etiquettes autour de toi"));
            return;
        }
        String rest = args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "";
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "supprimer", "suppr", "remove" -> remove(p);
            case "liste", "list" -> list(p);
            case "modifier", "edit" -> {
                if (rest.isBlank()) p.sendMessage(Gui.text("&c/etiquette modifier <texte>"));
                else edit(p, rest);
            }
            case "item", "objet", "bloc" -> {
                if (!isAdmin(p)) p.sendMessage(Gui.text("&cReserve aux admins."));
                else if (rest.isBlank()) p.sendMessage(Gui.text("&c/etiquette item <texte>"));
                else giveItem(p, rest);
            }
            case "creer", "create" -> {
                if (rest.isBlank()) p.sendMessage(Gui.text("&c/etiquette creer <texte>"));
                else create(p, rest);
            }
            default -> create(p, String.join(" ", args));
        }
    }

    // ------------------------------------------------------------------ placing

    private Location target(Player p) {
        Vector dir = p.getEyeLocation().getDirection();
        RayTraceResult hit = p.rayTraceBlocks(6.0);
        World w = p.getWorld();
        Location at = hit != null && hit.getHitPosition() != null
                ? hit.getHitPosition().toLocation(w).subtract(dir.clone().multiply(0.35))
                : p.getEyeLocation().add(dir.clone().multiply(3.0));
        at.add(0, plugin.getConfig().getDouble("labels.y-offset", -0.4), 0);
        at.setYaw(0);
        at.setPitch(0);
        return at;
    }

    private List<String> lines(String raw) {
        int max = Math.max(1, plugin.getConfig().getInt("labels.max-lines", 5));
        List<String> out = new ArrayList<>();
        for (String l : raw.split("\\|")) {
            if (!l.isBlank()) out.add(l.trim());
            if (out.size() >= max) break;
        }
        return out;
    }

    private boolean validate(Player p, String raw) {
        int max = plugin.getConfig().getInt("labels.max-length", 120);
        if (raw.length() > max) {
            p.sendMessage(Gui.text("&cTexte trop long (" + max + " caracteres maximum)."));
            return false;
        }
        if (lines(raw).isEmpty()) {
            p.sendMessage(Gui.text("&cTexte vide."));
            return false;
        }
        if (!isAdmin(p)) {
            int limit = plugin.getConfig().getInt("labels.max-per-player", 20);
            long mine = p.getWorld().getEntitiesByClass(ArmorStand.class).stream()
                    .filter(this::isLabel)
                    .filter(s -> p.getUniqueId().toString().equals(
                            s.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING)))
                    .count();
            if (mine >= limit * 1L) {
                p.sendMessage(Gui.text("&cTu as deja trop d'etiquettes (" + limit + " lignes maximum)."));
                return false;
            }
        }
        return true;
    }

    private void create(Player p, String raw) {
        if (!canCreate(p)) {
            p.sendMessage(Gui.text("&cTu n'as pas la permission de poser des etiquettes."));
            return;
        }
        if (!validate(p, raw)) return;
        spawn(target(p), raw, p.getUniqueId().toString());
        p.sendMessage(Gui.text("&aEtiquette posee. &7(/etiquette supprimer pour l'enlever)"));
    }

    private void spawn(Location base, String raw, String owner) {
        World w = base.getWorld();
        String group = UUID.randomUUID().toString();
        List<String> lines = lines(raw);
        for (int i = 0; i < lines.size(); i++) {
            Location at = base.clone().add(0, -i * LINE_HEIGHT, 0);
            final String line = lines.get(i);
            w.spawn(at, ArmorStand.class, s -> {
                s.setVisible(false);
                s.setGravity(false);
                s.setMarker(true);
                s.setSmall(true);
                s.setBasePlate(false);
                s.setArms(false);
                s.setSilent(true);
                s.setInvulnerable(true);
                s.setPersistent(true);
                s.setCanMove(false);
                s.setCollidable(false);
                s.customName(parse(line));
                s.setCustomNameVisible(true);
                s.getPersistentDataContainer().set(labelKey, PersistentDataType.BYTE, (byte) 1);
                s.getPersistentDataContainer().set(textKey, PersistentDataType.STRING, raw);
                s.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner);
                s.getPersistentDataContainer().set(groupKey, PersistentDataType.STRING, group);
            });
        }
    }

    // ------------------------------------------------------------------ "text block" item

    private void giveItem(Player p, String raw) {
        ItemStack item = new ItemStack(Material.NAME_TAG);
        item.editMeta(m -> {
            m.displayName(Gui.text("&eEtiquette"));
            List<Component> lore = new ArrayList<>();
            lore.add(Gui.text("&7Clic droit : pose ce texte en l'air"));
            for (String l : lines(raw)) lore.add(parse(l));
            m.lore(lore);
            m.setEnchantmentGlintOverride(true);
            m.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, raw);
        });
        Gui.give(p, item);
        p.sendMessage(Gui.text("&aObjet etiquette donne."));
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (item == null || !item.hasItemMeta()) return;
        String raw = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (raw == null) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setCancelled(true);
        Player p = e.getPlayer();
        spawn(target(p), raw, p.getUniqueId().toString());
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        p.sendMessage(Gui.text("&aEtiquette posee."));
    }

    // ------------------------------------------------------------------ nearest / remove / edit / list

    private ArmorStand nearest(Player p, double radius) {
        ArmorStand best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : p.getNearbyEntities(radius, radius, radius)) {
            if (!isLabel(e)) continue;
            double d = e.getLocation().distanceSquared(p.getLocation());
            if (d < bestD) {
                bestD = d;
                best = (ArmorStand) e;
            }
        }
        return best;
    }

    private List<ArmorStand> group(ArmorStand any) {
        String g = any.getPersistentDataContainer().get(groupKey, PersistentDataType.STRING);
        List<ArmorStand> out = new ArrayList<>();
        out.add(any);
        if (g == null) return out;
        for (Entity e : any.getNearbyEntities(0.6, 3, 0.6)) {
            if (isLabel(e) && g.equals(e.getPersistentDataContainer().get(groupKey, PersistentDataType.STRING))) {
                out.add((ArmorStand) e);
            }
        }
        return out;
    }

    private void remove(Player p) {
        ArmorStand s = nearest(p, 6);
        if (s == null) {
            p.sendMessage(Gui.text("&cAucune etiquette a moins de 6 blocs."));
        } else if (!canEdit(p, s)) {
            p.sendMessage(Gui.text("&cCette etiquette ne t'appartient pas."));
        } else {
            for (ArmorStand st : group(s)) st.remove();
            p.sendMessage(Gui.text("&aEtiquette supprimee."));
        }
    }

    private void edit(Player p, String raw) {
        ArmorStand s = nearest(p, 6);
        if (s == null) {
            p.sendMessage(Gui.text("&cAucune etiquette a moins de 6 blocs."));
        } else if (!canEdit(p, s)) {
            p.sendMessage(Gui.text("&cCette etiquette ne t'appartient pas."));
        } else if (validateLength(p, raw)) {
            List<ArmorStand> g = group(s);
            Location top = g.stream().max(Comparator.comparingDouble(a -> a.getLocation().getY())).get().getLocation();
            String owner = s.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
            for (ArmorStand st : g) st.remove();
            spawn(top, raw, owner == null ? p.getUniqueId().toString() : owner);
            p.sendMessage(Gui.text("&aEtiquette modifiee."));
        }
    }

    private boolean validateLength(Player p, String raw) {
        if (raw.length() > plugin.getConfig().getInt("labels.max-length", 120) || lines(raw).isEmpty()) {
            p.sendMessage(Gui.text("&cTexte invalide ou trop long."));
            return false;
        }
        return true;
    }

    private void list(Player p) {
        Map<String, String> seen = new LinkedHashMap<>();
        List<Entity> near = p.getNearbyEntities(30, 30, 30).stream().filter(this::isLabel)
                .sorted(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation()))).toList();
        for (Entity e : near) {
            String g = e.getPersistentDataContainer().get(groupKey, PersistentDataType.STRING);
            String t = e.getPersistentDataContainer().get(textKey, PersistentDataType.STRING);
            String key = g == null ? e.getUniqueId().toString() : g;
            if (seen.size() < 10 && !seen.containsKey(key)) {
                seen.put(key, (t == null ? "?" : t.replace("|", " / ")) + " &7(" + (int) e.getLocation().distance(p.getLocation()) + " blocs)");
            }
        }
        if (seen.isEmpty()) {
            p.sendMessage(Gui.text("&7Aucune etiquette a moins de 30 blocs."));
            return;
        }
        for (String line : seen.values()) p.sendMessage(Gui.text("&8- &f" + line));
    }
}
