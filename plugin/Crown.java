package mc.onecraft;

import com.gmail.goosius.siegewar.SiegeWarAPI;
import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.TownySettings;
import com.palmergames.bukkit.towny.TownyUniverse;
import com.palmergames.bukkit.towny.command.NationCommand;
import com.palmergames.bukkit.towny.command.TownCommand;
import com.palmergames.bukkit.towny.exceptions.TownyException;
import com.palmergames.bukkit.towny.object.Coord;
import com.palmergames.bukkit.towny.object.Nation;
import com.palmergames.bukkit.towny.object.Resident;
import com.palmergames.bukkit.towny.object.Town;
import com.palmergames.bukkit.towny.object.TownyWorld;
import com.palmergames.bukkit.towny.object.WorldCoord;
import com.palmergames.bukkit.towny.utils.ProximityUtil;
import java.nio.file.Files;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Only the server owner's local, pinned Java profiles can initialize this nation. */
final class Crown {
    private static final String CITY = "OnecraftCity", COUNTRY = "Onecraft";
    private final OnecraftWorld plugin;
    private final TownyAPI api = TownyAPI.getInstance();
    private final Random random = new Random();
    private final Map<UUID, String> rulers = new LinkedHashMap<>();
    private UUID country, capital;

    Crown(OnecraftWorld plugin) { this.plugin = plugin; }

    boolean managed(Nation nation) {
        return nation != null && country != null && country.equals(nation.getUUID());
    }

    boolean coKing(Nation nation, UUID id) {
        if (!managed(nation) || !rulers.containsKey(id) || !nation.hasCapital()
                || !nation.getCapital().getUUID().equals(capital)) return false;
        Resident resident = api.getResident(id);
        return resident != null && resident.getTownOrNull() == nation.getCapital();
    }

    void start(FoundingLand land) {
        var directory = plugin.getDataFolder().toPath();
        var file = directory.resolve("founders.txt");
        if (!Files.exists(file)) return;
        try {
            if (!Bukkit.getOnlineMode()) throw new IllegalStateException("online-mode=true が必要です");
            var lines = Files.readAllLines(file);
            for (String line : lines) {
                String[] pair = line.split(" ", -1);
                if (pair.length != 2 || !pair[1].matches("[a-zA-Z0-9_]{3,16}"))
                    throw new IllegalArgumentException("founders.txt の形式が不正です");
                UUID id = UUID.fromString(pair[0]);
                if (id.version() != 4) throw new IllegalArgumentException("Java UUID が不正です");
                rulers.put(id, pair[1]);
            }
            if (lines.size() != 2 || rulers.size() != 2) throw new IllegalArgumentException("共同国王は2人必要です");
            var issued = directory.resolve(".ops-issued");
            if (!Files.exists(issued)) {
                List<OfflinePlayer> accounts = new ArrayList<>();
                for (var entry : rulers.entrySet()) {
                    OfflinePlayer account = Bukkit.getOfflinePlayer(entry.getValue());
                    if (!account.getUniqueId().equals(entry.getKey()) || account.isBanned())
                        throw new IllegalStateException("Java UUID 不一致または参加禁止 " + entry.getValue());
                    accounts.add(account);
                }
                // Reserve once before granting. A restart must never undo an intentional deop.
                Files.createFile(issued);
                for (OfflinePlayer account : accounts) {
                    account.setWhitelisted(true);
                    account.setOp(true);
                }
                plugin.getLogger().info("共同国王2人を OP と参加許可リストに登録しました");
            }
            String saved = plugin.getConfig().getString("crown.town");
            String nation = plugin.getConfig().getString("crown.nation");
            if (saved != null) capital = UUID.fromString(saved);
            if (nation != null) {
                country = UUID.fromString(nation);
                Nation n = api.getNation(country);
                if (n != null && n.hasCapital() && n.getCapital().getUUID().equals(capital))
                    land.found(n);
                return; // Do not recreate a nation deliberately disbanded by the players.
            }
            if (capital != null) finish(api.getTown(capital));
            else findSite(32);
        } catch (Exception e) { failed(e); }
    }

    private void failed(Exception e) {
        plugin.getLogger().log(Level.SEVERE, "管理国家を初期化できません。既存の町・国や所属は上書きしません。", e);
    }

    private void findSite(int left) {
        if (left <= 0) throw new IllegalStateException("首都の空き地が見つかりません。再起動で再試行します");
        if (api.getTown(CITY) != null || api.getNation(COUNTRY) != null)
            throw new IllegalStateException("同名の町または国があります");
        World world = Bukkit.getWorlds().get(0);
        TownyWorld tw = api.getTownyWorld(world);
        if (tw == null || !tw.isClaimable()) throw new IllegalStateException("領土取得が許可されていません");
        var start = world.getSpawnLocation();
        var site = LandPlan.pick(LandPlan.Size.LARGE, TownySettings.getTownBlockSize(),
            start.getBlockX(), start.getBlockZ(), random);
        int x = site.blockX(), z = site.blockZ();
        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, error) -> {
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    if (error == null && chunk != null && chunk.isLoaded() && FoundingLand.dry(world, site)) {
                        var ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                        var spawn = new Location(world, x + .5, ground.getY() + 1, z + .5);
                        var key = new Coord(site.x(), site.z());
                        if (world.getWorldBorder().isInside(spawn) && !SiegeWarAPI.isLocationInActiveSiegeZone(spawn)
                                && !new WorldCoord(world, site.x(), site.z()).hasTownBlock() && farEnough(tw, key)
                                && spawn.getBlock().isPassable() && spawn.clone().add(0, 1, 0).getBlock().isPassable()) {
                            create(tw, key, spawn);
                            return;
                        }
                    }
                    findSite(left - 1);
                } catch (Exception e) { failed(e); }
            });
        });
    }

    private boolean farEnough(TownyWorld world, Coord key) {
        try {
            ProximityUtil.allowTownHomeBlockOrThrow(world, key, null, true);
            return true;
        } catch (TownyException blocked) { return false; }
    }

    private Resident resident(UUID id) throws TownyException {
        Resident r = api.getResident(id);
        if (r != null) return r;
        String name = rulers.get(id);
        if (api.getResident(name) != null) throw new IllegalStateException("同名の住民があります " + name);
        r = TownyUniverse.getInstance().getDataSource().newResident(name, id);
        r.setRegistered(System.currentTimeMillis());
        r.setLastOnline(System.currentTimeMillis());
        r.save();
        return r;
    }

    private void create(TownyWorld world, Coord key, Location spawn) throws TownyException {
        if (api.getTown(CITY) != null || api.getNation(COUNTRY) != null)
            throw new IllegalStateException("町名または国名が使用中です");
        var ids = rulers.keySet().iterator();
        Resident first = resident(ids.next()), second = resident(ids.next());
        if (first.hasTown() || second.hasTown() || first.isNPC() || second.isNPC())
            throw new IllegalStateException("共同国王が別の町に所属中、または NPC です");
        Town town = TownCommand.newTown(world, CITY, first, key, spawn, null);
        capital = town.getUUID();
        plugin.getConfig().set("crown.town", capital.toString());
        plugin.saveConfig();
        finish(town);
    }

    private void finish(Town town) throws TownyException {
        if (town == null || town.getMayor() == null || !rulers.containsKey(town.getMayor().getUUID())
                || town.getNationOrNull() != null || api.getNation(COUNTRY) != null)
            throw new IllegalStateException("首都または国名を確認してください");
        for (UUID id : rulers.keySet()) {
            Resident r = resident(id);
            if (!r.hasTown()) TownCommand.townAddResident(town, r);
            if (r.getTownOrNull() != town) throw new IllegalStateException("共同国王が別の町に所属中です");
        }
        // OnecraftWorld handles NewNationEvent on the next tick, after these IDs are saved.
        Nation n = NationCommand.newNation(COUNTRY, town);
        country = n.getUUID();
        plugin.getConfig().set("crown.nation", country.toString());
        plugin.saveConfig();
        plugin.getLogger().info("管理国家 Onecraft の建国が完了しました。共同国王 " + names());
    }

    private String names() {
        var names = new ArrayList<String>();
        for (UUID id : rulers.keySet()) {
            if (coKing(api.getNation(country), id)) names.add(api.getResident(id).getName());
        }
        return String.join("・", names);
    }

    void command(CommandSender sender, String[] args) {
        Nation n = country == null ? null : api.getNation(country);
        if (n == null || !n.hasCapital() || n.getKing() == null) {
            sender.sendMessage("管理国家は未登録です。");
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("take")) {
            if (!(sender instanceof Player p) || !coKing(n, p.getUniqueId())
                    || !coKing(n, n.getKing().getUUID()) || SiegeWarAPI.hasActiveSiege(n.getCapital())) {
                sender.sendMessage("交代できるのは包囲中でない首都の共同国王だけです。");
                return;
            }
            Resident next = api.getResident(p.getUniqueId());
            if (n.getKing() != next) {
                n.getCapital().setMayor(next);
                n.getCapital().save();
                n.save();
                plugin.getLogger().info("Towny 代表交代 " + next.getName());
            }
        }
        sender.sendMessage(n.getName() + " ／ 共同国王 " + names() + " ／ Towny 代表 " + n.getKing().getName()
            + "\n/crown take で自分を代表にできます。");
    }
}
