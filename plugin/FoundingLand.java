package mc.onecraft;

import com.gmail.goosius.siegewar.SiegeWarAPI;
import com.palmergames.bukkit.towny.Towny;
import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.TownySettings;
import com.palmergames.bukkit.towny.event.TownPreClaimEvent;
import com.palmergames.bukkit.towny.exceptions.TownyException;
import com.palmergames.bukkit.towny.object.Nation;
import com.palmergames.bukkit.towny.object.Town;
import com.palmergames.bukkit.towny.object.TownBlock;
import com.palmergames.bukkit.towny.object.WorldCoord;
import com.palmergames.bukkit.towny.tasks.TownClaim;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;

/** One founding grant per capital. Only the terrain lookup runs asynchronously. */
final class FoundingLand implements Listener {
    private final OnecraftWorld plugin;
    private final Random random = new Random();
    private final Set<UUID> busy = new HashSet<>();
    private final Map<UUID, Long> retryAt = new HashMap<>();

    FoundingLand(OnecraftWorld plugin) { this.plugin = plugin; }

    void found(Nation nation) {
        String path = "land." + nation.getCapital().getUUID();
        if (plugin.getConfig().getString(path + ".size") == null) {
            plugin.getConfig().set(path + ".size", (plugin.managed(nation) ? LandPlan.Size.LARGE : LandPlan.Size.draw(random)).name());
        }
        plugin.getConfig().set("founders." + nation.getUUID(), path);
        plugin.saveConfig();
        begin(nation, null);
    }

    @EventHandler public void joined(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Nation n = TownyAPI.getInstance().getNation(player);
            if (plugin.rules(n, player.getUniqueId())) begin(n, player);
        }, 40L);
    }

    void show(Player player) {
        Nation n = TownyAPI.getInstance().getNation(player);
        String path = n == null ? null : plugin.getConfig().getString("founders." + n.getUUID());
        if (path == null) {
            player.sendMessage("この国には建国時の抽選記録がありません。");
            return;
        }
        String result = plugin.getConfig().getString(path + ".result");
        if (result != null) {
            player.sendMessage("建国時の新領土 ／ " + result);
            return;
        }
        var size = LandPlan.Size.valueOf(plugin.getConfig().getString(path + ".size"));
        player.sendMessage("新領土の規模は「" + size.title + "」。場所はまだ確定していません。");
        if (plugin.rules(n, player.getUniqueId())) begin(n, player);
    }

    private void begin(Nation n, Player requestedBy) {
        var cfg = plugin.getConfig();
        String path = cfg.getString("founders." + n.getUUID());
        if (path == null || cfg.getString(path + ".result") != null || busy.contains(n.getUUID())) return;
        if (System.currentTimeMillis() < retryAt.getOrDefault(n.getUUID(), 0L)) return;
        Player king = requestedBy != null ? requestedBy : Bukkit.getPlayer(n.getKing().getUUID());
        if (king == null && !plugin.managed(n)) return;
        if (!path.equals("land." + n.getCapital().getUUID())) {
            tell(king, "建国時の首都が変更されています。運営に連絡してください。");
            return;
        }
        var size = LandPlan.Size.valueOf(cfg.getString(path + ".size"));
        World world = Bukkit.getWorlds().get(0);
        var tw = TownyAPI.getInstance().getTownyWorld(world);
        if (tw == null || !tw.isClaimable()) {
            tell(king, "メインワールドで領土の取得が許可されていません。");
            return;
        }
        tell(king, "§a新領土は「" + size.title + "」です。空き地を探しています。");
        busy.add(n.getUUID());
        new Search(n, king, world, path, size).next();
    }

    private void tell(Player player, String message) {
        if (player != null) player.sendMessage(message);
        else plugin.getLogger().info(Rules.plain(message.replaceAll("§.", "")));
    }

    static boolean dry(World world, LandPlan plan) {
        var ground = world.getHighestBlockAt(plan.blockX(), plan.blockZ(), HeightMap.MOTION_BLOCKING_NO_LEAVES);
        var type = ground.getType();
        return type.isSolid() && !ground.isLiquid() && type != Material.MAGMA_BLOCK
            && type != Material.CACTUS && type != Material.POWDER_SNOW;
    }

    private final class Search {
        final Nation nation;
        final Town town;
        final Player king;
        final World world;
        final String path;
        final LandPlan.Size size;
        int remaining = 24;

        Search(Nation nation, Player king, World world, String path, LandPlan.Size size) {
            this.nation = nation;
            this.town = nation.getCapital();
            this.king = king;
            this.world = world;
            this.path = path;
            this.size = size;
        }

        boolean valid() {
            return TownyAPI.getInstance().getNation(nation.getUUID()) == nation && nation.getCapital() == town
                && (king == null ? plugin.managed(nation) : king.isOnline() && plugin.rules(nation, king.getUniqueId()))
                && plugin.getConfig().getString(path + ".result") == null;
        }

        void next() {
            if (!valid()) { busy.remove(nation.getUUID()); return; }
            if (remaining-- <= 0 || SiegeWarAPI.hasActiveSiege(town)) {
                busy.remove(nation.getUUID());
                retryAt.put(nation.getUUID(), System.currentTimeMillis() + 60000);
                tell(king, "新領土を確保できませんでした。包囲中は取得できません。1分後に /ocland で同じ規模のまま再探索できます。");
                return;
            }
            var spawn = world.getSpawnLocation();
            var plan = LandPlan.pick(size, TownySettings.getTownBlockSize(), spawn.getBlockX(), spawn.getBlockZ(), random);
            if (Math.abs((long) plan.blockX()) + size.side * plan.unit() >= world.getWorldBorder().getSize()/2
                    || Math.abs((long) plan.blockZ()) + size.side * plan.unit() >= world.getWorldBorder().getSize()/2
                    || vacant(plan).isEmpty()) {
                later();
                return;
            }
            world.getChunkAtAsync(plan.blockX() >> 4, plan.blockZ() >> 4).whenComplete((chunk, error) -> {
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    try {
                        if (!valid()) { busy.remove(nation.getUUID()); return; }
                        if (error != null || chunk == null || !chunk.isLoaded() || !dry(world, plan) || !claim(plan)) later();
                    } catch (RuntimeException ex) {
                        busy.remove(nation.getUUID());
                        tell(king, "領土処理に失敗しました。運営に連絡してください。");
                        throw ex;
                    }
                });
            });
        }

        void later() { Bukkit.getScheduler().runTaskLater(plugin, this::next, 2L); }

        List<Rules.Cell> vacant(LandPlan plan) {
            return plan.plots(c -> !new WorldCoord(world, c.x(), c.z()).hasTownBlock());
        }

        boolean claim(LandPlan plan) {
            var cells = vacant(plan);
            if (cells.isEmpty() || SiegeWarAPI.hasActiveSiege(town)) return false;
            var coords = new ArrayList<WorldCoord>(cells.size());
            for (var c : cells) coords.add(new WorldCoord(world, c.x(), c.z()));
            int bonus = town.hasUnlimitedClaims() ? 0 : plan.count();
            int before = town.getBonusBlocks();
            town.addBonusBlocks(bonus);
            try {
                if (!town.hasUnlimitedClaims() && town.availableTownBlocks() < coords.size()) return false;
                for (var coord : coords) {
                    // Check the detached site like an outpost, without setting an outpost spawn at the king's feet.
                    TownyAPI.getInstance().testTownClaimOrThrow(town, coord, true, false);
                    var plot = new TownBlock(coord);
                    int offset = plan.unit() / 2;
                    var center = new Location(world, coord.getX() * plan.unit() + offset, 0,
                        coord.getZ() * plan.unit() + offset);
                    if (SiegeWarAPI.isLocationInActiveSiegeZone(center)) return false;
                    var check = new TownPreClaimEvent(town, plot, king, true, false, false);
                    Bukkit.getPluginManager().callEvent(check);
                    if (check.isCancelled()) return false;
                }
                if (!valid() || coords.stream().anyMatch(WorldCoord::hasTownBlock)) return false;
            } catch (TownyException blocked) {
                return false;
            } finally {
                town.setBonusBlocks(before);
            }
            String description = plan.dimensions() + " ／ " + world.getName()
                + " X=" + plan.blockX() + " Z=" + plan.blockZ();
            // Journal before Towny writes. A crash must not grant a second area or duplicate bonus.
            plugin.getConfig().set(path + ".result", "要確認 ／ " + description);
            plugin.saveConfig();
            town.addBonusBlocks(bonus);
            try {
                new TownClaim(Towny.getPlugin(), king, town, new ArrayList<>(coords), false, true, false).run();
            } finally {
                int owned = (int) coords.stream().filter(c -> c.getTownOrNull() == town).count();
                town.setBonusBlocks(before + Math.min(owned, bonus));
                town.save();
                busy.remove(nation.getUUID());
                retryAt.remove(nation.getUUID());
                if (owned != coords.size()) {
                    tell(king, "領土登録が一部未完了です。運営に連絡してください。");
                    plugin.getLogger().warning("Towny grant incomplete " + town.getUUID() + " " + description + " " + owned);
                }
            }
            if (coords.stream().anyMatch(c -> c.getTownOrNull() != town)) return true;
            plugin.getConfig().set(path + ".result", description);
            plugin.saveConfig();
            tell(king, "§a新領土を確保しました！ " + description + " §7/ocland");
            plugin.landGranted(nation, plan);
            return true;
        }
    }
}
