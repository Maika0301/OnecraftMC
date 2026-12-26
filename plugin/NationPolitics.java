package mc.onecraft;

import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.event.CancellableTownyEvent;
import com.palmergames.bukkit.towny.event.NationAddTownEvent;
import com.palmergames.bukkit.towny.event.NationPreAddTownEvent;
import com.palmergames.bukkit.towny.event.TownAddResidentEvent;
import com.palmergames.bukkit.towny.event.TownPreAddResidentEvent;
import com.palmergames.bukkit.towny.event.nation.NationPreInviteTownEvent;
import com.palmergames.bukkit.towny.event.nation.NationPreMergeEvent;
import com.palmergames.bukkit.towny.event.town.TownPreMergeEvent;
import com.palmergames.bukkit.towny.object.Nation;
import com.palmergames.bukkit.towny.object.Town;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;

final class NationPolitics implements Listener {
    private static final String CAP = "extremism-max-residents";
    private final OnecraftWorld plugin;
    private final int limit;
    // Towny can dispatch membership checks off the server thread. Only read this cache there.
    private final Map<UUID, Ideology> policies = new ConcurrentHashMap<>();

    NationPolitics(OnecraftWorld plugin) {
        this.plugin = plugin;
        var config = plugin.getConfig();
        limit = Ideology.cap(config.getInt(CAP));
        if (config.getInt(CAP) != limit) {
            config.set(CAP, limit);
            plugin.saveConfig();
        }
        for (Nation nation : TownyAPI.getInstance().getNations()) {
            String value = config.getString("ideologies." + nation.getUUID(), "NONE");
            Ideology.parse(value).filter(i -> i != Ideology.NONE)
                .ifPresent(i -> policies.put(nation.getUUID(), i));
        }
        audit();
    }

    Ideology current(Nation nation) {
        return policies.getOrDefault(nation.getUUID(), Ideology.NONE);
    }

    private void save(Nation nation, Ideology next) {
        UUID id = nation.getUUID();
        if (next == Ideology.NONE) policies.remove(id);
        else policies.put(id, next);
        plugin.getConfig().set("ideologies." + id, next == Ideology.NONE ? null : next.name());
        plugin.saveConfig();
    }

    private String summary(Nation nation) {
        Ideology policy = current(nation);
        return Rules.plain(nation.getName()) + " ／ " + policy.label + " ／ 国民 " + nation.getNumResidents()
            + (policy == Ideology.EXTREMISM ? " / " + limit : "") + " 人";
    }

    private String reason() {
        return "過激主義の上限は国王を含めて " + limit + " 人です。国王は /ideology clear で解除できます。";
    }

    void command(CommandSender sender, String[] args) {
        var api = TownyAPI.getInstance();
        if (args.length == 2 && args[0].equalsIgnoreCase("show")) {
            Nation target = api.getNation(args[1]);
            sender.sendMessage(target == null ? "その国は見つかりません。" : summary(target));
            return;
        }
        Nation own = sender instanceof Player p ? api.getNation(p) : null;
        if (args.length == 0 || (args.length == 1 && args[0].equalsIgnoreCase("list"))) {
            if (own != null) sender.sendMessage(summary(own));
            sender.sendMessage(Ideology.choices() + "\n過激主義は1か国 " + limit + " 人まで。"
                + "\n/ideology set 民主主義 ｜ /ideology clear ｜ /ideology show 国名");
            return;
        }
        if (!(sender instanceof Player player) || own == null || !own.hasCapital() || own.getKing() == null
                || !player.getUniqueId().equals(own.getKing().getUUID())) {
            sender.sendMessage("自国の主義を変更できるのは国王だけです。");
            return;
        }
        String text = args.length == 1 ? args[0] :
            (args.length == 2 && args[0].equalsIgnoreCase("set") ? args[1] : "");
        var next = Ideology.parse(text).orElse(null);
        if (next == null) {
            sender.sendMessage("選択できる主義は /ideology list で確認できます。");
        } else if (!next.allows(own.getNumResidents(), 0, limit)) {
            sender.sendMessage(reason());
        } else {
            if (current(own) != next) save(own, next);
            sender.sendMessage(summary(own));
        }
    }

    private void check(CancellableTownyEvent event, Nation target, Nation from, int incoming) {
        if (target == null || (from != null && from.getUUID().equals(target.getUUID()))) return;
        if (current(target) == Ideology.EXTREMISM &&
                !Ideology.EXTREMISM.allows(target.getNumResidents(), incoming, limit)) {
            event.setCancelMessage(reason());
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void resident(TownPreAddResidentEvent event) {
        check(event, event.getTown().getNationOrNull(), event.getResident().getNationOrNull(), 1);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void invite(NationPreInviteTownEvent event) {
        Town joining = event.getInvitedTown();
        check(event, event.getNation(), joining.getNationOrNull(), joining.getNumResidents());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void town(NationPreAddTownEvent event) {
        Town joining = event.getTown();
        check(event, event.getNation(), joining.getNationOrNull(), joining.getNumResidents());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void mergeTowns(TownPreMergeEvent event) {
        Town joining = event.getSuccumbingTown();
        check(event, event.getRemainingTown().getNationOrNull(), joining.getNationOrNull(), joining.getNumResidents());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void mergeNations(NationPreMergeEvent event) {
        check(event, event.getRemainingNation(), event.getNation(), event.getNation().getNumResidents());
    }

    // Conquest, administrative changes and overlapping invitations can bypass cancellable events.
    @EventHandler(priority = EventPriority.MONITOR)
    public void added(TownAddResidentEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> reconcile(event.getTown().getNationOrNull()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void annexed(NationAddTownEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> reconcile(event.getNation()));
    }

    private void reconcile(Nation nation) {
        if (nation == null || current(nation) != Ideology.EXTREMISM
                || Ideology.EXTREMISM.allows(nation.getNumResidents(), 0, limit)) return;
        save(nation, Ideology.NONE);
        String message = Rules.plain(nation.getName()) + " の国民が上限 " + limit + " 人を超えたため主義を解除しました。";
        plugin.getLogger().info(message);
        if (nation.hasCapital() && nation.getKing() != null) {
            Player king = Bukkit.getPlayer(nation.getKing().getUUID());
            if (king != null) king.sendMessage(message);
        }
    }

    void audit() {
        policies.forEach((id, policy) -> {
            if (policy == Ideology.EXTREMISM) reconcile(TownyAPI.getInstance().getNation(id));
        });
    }
}
