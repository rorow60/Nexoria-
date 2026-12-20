package dev.customcreations;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * /trade : player-to-player item trade.
 * /trade <joueur> sends a request, /trade accept opens a window for both: left = your offer (editable),
 * right = their offer (read only). Both must press "Accepter"; changing an offer cancels the acceptances.
 */
public final class TradeService implements Listener {

    private static final int[] OWN = grid(0);
    private static final int[] THEIRS = grid(5);

    private record Request(UUID from, long expires) {}

    private final CustomCreationsPlugin plugin;
    private final Map<UUID, Request> requests = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();

    public TradeService(CustomCreationsPlugin plugin) {
        this.plugin = plugin;
    }

    private static int[] grid(int firstColumn) {
        int[] out = new int[20];
        int i = 0;
        for (int r = 0; r < 5; r++) {
            for (int c = firstColumn; c < firstColumn + 4; c++) out[i++] = r * 9 + c;
        }
        return out;
    }

    // ------------------------------------------------------------------ command

    public void handle(Player p, String[] args) {
        if (args.length == 0) {
            p.sendMessage(Gui.text("&e/trade <joueur> &7: proposer un echange"));
            p.sendMessage(Gui.text("&e/trade accept &7: accepter la demande recue"));
            p.sendMessage(Gui.text("&e/trade deny &7: refuser"));
            return;
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("accept") || sub.equals("accepter")) {
            Request r = requests.get(p.getUniqueId());
            Player from = r == null ? null : Bukkit.getPlayer(r.from());
            if (r == null || r.expires() < System.currentTimeMillis() || from == null) {
                requests.remove(p.getUniqueId());
                p.sendMessage(Gui.text("&cAucune demande d'echange en attente."));
                return;
            }
            requests.remove(p.getUniqueId());
            start(from, p);
            return;
        }
        if (sub.equals("deny") || sub.equals("refuser")) {
            Request r = requests.remove(p.getUniqueId());
            if (r != null) {
                Player from = Bukkit.getPlayer(r.from());
                if (from != null) from.sendMessage(Gui.text("&c" + p.getName() + " a refuse l'echange."));
            }
            p.sendMessage(Gui.text("&7Demande refusee."));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || target.equals(p)) {
            p.sendMessage(Gui.text("&cJoueur introuvable (il doit etre en ligne, ce n'est pas toi)."));
            return;
        }
        if (sessions.containsKey(p.getUniqueId()) || sessions.containsKey(target.getUniqueId())) {
            p.sendMessage(Gui.text("&cUn des deux joueurs est deja en train d'echanger."));
            return;
        }
        Request back = requests.get(p.getUniqueId());
        if (back != null && back.from().equals(target.getUniqueId()) && back.expires() > System.currentTimeMillis()) {
            requests.remove(p.getUniqueId());
            start(target, p);
            return;
        }
        requests.put(target.getUniqueId(), new Request(p.getUniqueId(), System.currentTimeMillis() + 60_000L));
        p.sendMessage(Gui.text("&aDemande d'echange envoyee a &f" + target.getName() + " &7(expire dans 60 s)"));
        target.sendMessage(Gui.text("&e" + p.getName() + " te propose un echange. &7Tape &f/trade accept &7ou clique : ")
                .append(Component.text("[Accepter]", NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.runCommand("/trade accept")))
                .append(Component.text(" "))
                .append(Component.text("[Refuser]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand("/trade deny"))));
    }

    private void start(Player a, Player b) {
        if (sessions.containsKey(a.getUniqueId()) || sessions.containsKey(b.getUniqueId())) return;
        Session s = new Session(a, b);
        sessions.put(a.getUniqueId(), s);
        sessions.put(b.getUniqueId(), s);
        s.open();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        requests.remove(id);
        Session s = sessions.get(id);
        if (s != null) s.cancel(e.getPlayer().getName() + " s'est deconnecte.");
    }

    // ------------------------------------------------------------------ session

    private final class Session {
        final Player a;
        final Player b;
        final Gui ga;
        final Gui gb;
        boolean accA;
        boolean accB;
        boolean done;
        List<ItemStack> lastA = new ArrayList<>();
        List<ItemStack> lastB = new ArrayList<>();

        Session(Player a, Player b) {
            this.a = a;
            this.b = b;
            this.ga = build(a, b);
            this.gb = build(b, a);
            refresh();
        }

        private Gui build(Player self, Player other) {
            Gui g = new Gui("Echange avec " + other.getName(), 6);
            g.editable(OWN);
            g.onChange(this::changed);
            g.onClose(ev -> cancel(self.getName() + " a ferme l'echange."));
            g.set(48, Gui.item(Material.GRAY_DYE, "&eAccepter l'echange"), ev -> accept(self));
            g.set(49, Gui.item(Material.BARRIER, "&cAnnuler"), ev -> self.closeInventory());
            g.fill(Material.GRAY_STAINED_GLASS_PANE);
            return g;
        }

        void open() {
            ga.open(a);
            gb.open(b);
        }

        private List<ItemStack> offer(Gui g) {
            List<ItemStack> out = new ArrayList<>();
            for (int slot : OWN) {
                ItemStack it = g.getInventory().getItem(slot);
                out.add(it == null ? null : it.clone());
            }
            return out;
        }

        void changed() {
            if (done) return;
            List<ItemStack> na = offer(ga);
            List<ItemStack> nb = offer(gb);
            if (!na.equals(lastA) || !nb.equals(lastB)) {
                accA = false;
                accB = false;
                lastA = na;
                lastB = nb;
            }
            refresh();
        }

        void refresh() {
            update(ga, gb, accA, accB);
            update(gb, ga, accB, accA);
        }

        private void update(Gui view, Gui other, boolean mine, boolean theirs) {
            Inventory inv = view.getInventory();
            Inventory oinv = other.getInventory();
            for (int i = 0; i < OWN.length; i++) {
                ItemStack it = oinv.getItem(OWN[i]);
                inv.setItem(THEIRS[i], it == null ? Gui.item(Material.GRAY_STAINED_GLASS_PANE, " ") : it.clone());
            }
            inv.setItem(46, Gui.item(mine ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE,
                    mine ? "&aTu as accepte" : "&cTu n'as pas accepte"));
            inv.setItem(52, Gui.item(theirs ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE,
                    theirs ? "&aL'autre a accepte" : "&cL'autre n'a pas accepte"));
            inv.setItem(48, mine ? Gui.item(Material.LIME_DYE, "&aAccepte &7(clic = retirer)")
                    : Gui.item(Material.GRAY_DYE, "&eAccepter l'echange"));
        }

        void accept(Player p) {
            if (done) return;
            if (p.equals(a)) accA = !accA;
            else accB = !accB;
            refresh();
            if (accA && accB) finish();
        }

        private List<ItemStack> collect(Gui g) {
            List<ItemStack> out = new ArrayList<>();
            for (int slot : OWN) {
                ItemStack it = g.getInventory().getItem(slot);
                if (it != null && !it.getType().isAir()) out.add(it);
                g.getInventory().setItem(slot, null);
            }
            return out;
        }

        private void closeLater(Player p, Gui g) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline() && p.getOpenInventory().getTopInventory() == g.getInventory()) p.closeInventory();
            });
        }

        void finish() {
            done = true;
            List<ItemStack> fromA = collect(ga);
            List<ItemStack> fromB = collect(gb);
            for (ItemStack it : fromA) Gui.give(b, it);
            for (ItemStack it : fromB) Gui.give(a, it);
            sessions.remove(a.getUniqueId());
            sessions.remove(b.getUniqueId());
            closeLater(a, ga);
            closeLater(b, gb);
            a.sendMessage(Gui.text("&aEchange termine avec " + b.getName() + " !"));
            b.sendMessage(Gui.text("&aEchange termine avec " + a.getName() + " !"));
            plugin.tutorial().complete(a, "trade");
            plugin.tutorial().complete(b, "trade");
        }

        void cancel(String reason) {
            if (done) return;
            done = true;
            for (ItemStack it : collect(ga)) Gui.give(a, it);
            for (ItemStack it : collect(gb)) Gui.give(b, it);
            sessions.remove(a.getUniqueId());
            sessions.remove(b.getUniqueId());
            closeLater(a, ga);
            closeLater(b, gb);
            if (a.isOnline()) a.sendMessage(Gui.text("&cEchange annule : " + reason));
            if (b.isOnline()) b.sendMessage(Gui.text("&cEchange annule : " + reason));
        }
    }
}
