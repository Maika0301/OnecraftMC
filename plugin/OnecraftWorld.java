package mc.onecraft;

import com.gmail.goosius.siegewar.events.SiegeEndEvent;
import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.event.NewNationEvent;
import com.palmergames.bukkit.towny.object.Government;
import com.palmergames.bukkit.towny.object.Nation;
import com.palmergames.bukkit.towny.object.Town;
import java.awt.Color;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.plugin.java.JavaPlugin;

public final class OnecraftWorld extends JavaPlugin implements Listener {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM/dd HH:mm")
        .withZone(ZoneId.of("Asia/Tokyo"));
    private static final Map<String, PatternType> SHAPES = Map.of(
        "circle", PatternType.CIRCLE, "cross", PatternType.STRAIGHT_CROSS,
        "x", PatternType.CROSS, "diamond", PatternType.RHOMBUS,
        "border", PatternType.BORDER, "top", PatternType.STRIPE_TOP,
        "bottom", PatternType.STRIPE_BOTTOM, "middle", PatternType.STRIPE_MIDDLE,
        "left", PatternType.STRIPE_LEFT, "right", PatternType.STRIPE_RIGHT);
    private Atlas atlas;
    private Crown crown;
    private NationPolitics politics;
    private FoundingLand land;
    private Arsenal arsenal;

    @Override public void onEnable() {
        crown = new Crown(this);
        politics = new NationPolitics(this);
        getServer().getPluginManager().registerEvents(politics, this);
        atlas = new Atlas(this);
        land = new FoundingLand(this);
        getServer().getPluginManager().registerEvents(land, this);
        arsenal = new Arsenal(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(arsenal, this);
        arsenal.install();
        for (World world : Bukkit.getWorlds()) expand(world);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            politics.audit();
            atlas.refresh();
        }, 100L, 600L);
        Bukkit.getScheduler().runTask(this, () -> crown.start(land));
        getLogger().info("OnecraftWorld ready");
    }

    @Override public void onDisable() {
        if (atlas != null) atlas.close();
        if (arsenal != null) arsenal.close();
    }

    private void expand(World world) {
        WorldBorder border = world.getWorldBorder();
        border.setCenter(0, 0);
        border.setSize(border.getMaxSize());
    }

    @EventHandler public void loaded(WorldLoadEvent event) { expand(event.getWorld()); }

    boolean rules(Nation nation, UUID id) {
        return nation != null && nation.hasCapital() && nation.getKing() != null
            && (id.equals(nation.getKing().getUUID()) || (crown != null && crown.coKing(nation, id)));
    }

    boolean managed(Nation nation) { return crown != null && crown.managed(nation); }

    String ideology(Nation nation) { return politics.current(nation).label; }

    Color color(Government owner) {
        String design = getConfig().getString("flags." + owner.getUUID());
        if (design != null) {
            String[] parts = design.split(" ");
            String dye = parts.length == 1 ? parts[0] : parts[1].split(":")[1];
            return new Color(DyeColor.valueOf(dye.toUpperCase(Locale.ROOT)).getColor().asRGB());
        }
        Color custom = owner.getMapColor();
        return custom != null ? custom : Color.getHSBColor(
            Math.floorMod(owner.getUUID().hashCode(), 360) / 360f, 0.68f, 0.87f);
    }

    Rules.Win lastWin(Town town) {
        String key = "results." + town.getUUID();
        String name = getConfig().getString(key + ".name");
        return name == null ? null : new Rules.Win(name, getConfig().getInt(key + ".rgb"));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void victory(SiegeEndEvent event) {
        // SiegeWar can fire this from a worker thread. Keep all state writes on the server thread.
        Bukkit.getScheduler().runTask(this, () -> {
            var siege = event.getSiege();
            String key = "results." + siege.getTown().getUUID();
            String id = siege.getUUID().toString();
            if (id.equals(getConfig().getString(key + ".id"))) return;
            String side = event.getSiegeWinner();
            String name = Rules.winner(side, event.getAttackerName(), event.getDefenderName());
            String title = Rules.plain(event.getBesiegedTownName()) + " 攻城戦";
            getConfig().set(key, null);
            getConfig().set(key + ".id", id);
            if (name == null || name.isBlank()) {
                publish(title, "決着なし");
            } else {
                var winner = side.equals("ATTACKERS") ? siege.getAttackingNationIfPossibleElseTown()
                    : siege.getDefendingNationIfPossibleElseTown();
                int rgb = winner == null ? 0xf5be42 : color(winner).getRGB();
                getConfig().set(key + ".name", Rules.plain(name));
                getConfig().set(key + ".rgb", rgb);
                publish(title, Rules.plain(name) + " が勝利！" + (side.equals("ATTACKERS") ? "（攻撃側）" : "（防衛側）"));
            }
            atlas.refresh();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void founding(NewNationEvent event) {
        Bukkit.getScheduler().runTask(this, () -> {
            Nation nation = event.getNation();
            if (TownyAPI.getInstance().getNation(nation.getUUID()) != nation) return;
            publish("建国速報", Rules.plain(nation.getName()) + " が誕生しました。");
            land.found(nation);
        });
    }

    void landGranted(Nation nation, LandPlan plan) {
        publish("領土速報", Rules.plain(nation.getName()) + " が新領土を獲得！ " + plan.dimensions());
        atlas.refresh();
    }

    private void publish(String heading, String body) {
        String article = DATE.format(Instant.now()) + "\n" + heading + "\n\n" + body;
        getConfig().set("news", Rules.prepend(article, getConfig().getStringList("news")));
        saveConfig();
        Bukkit.broadcastMessage("§6[世界新聞] §f" + heading + " ｜ " + body + " §7/ocnews");
    }

    private void newspaper(CommandSender sender, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("post")) {
            if (!sender.hasPermission("onecraft.editor")) {
                sender.sendMessage("発行には編集権限が必要です。");
                return;
            }
            String body = Rules.plain(String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            if (body.isBlank() || body.codePointCount(0, body.length()) > 72) {
                sender.sendMessage("/ocnews post 本文（1〜72文字）");
                return;
            }
            publish("編集部 ／ " + Rules.plain(sender.getName()), body);
            return;
        }
        List<String> issues = getConfig().getStringList("news");
        if (issues.isEmpty()) {
            sender.sendMessage("初号は建国・攻城戦の決着・編集部の投稿で発行されます。");
        } else if (args.length > 0 || !(sender instanceof Player player)) {
            int n;
            try { n = args.length == 0 ? 1 : Integer.parseInt(args[0]); }
            catch (NumberFormatException ex) { n = 0; }
            sender.sendMessage(n >= 1 && n <= issues.size() ? issues.get(n - 1) : "/ocnews 1〜" + issues.size());
        } else {
            var paper = new ItemStack(Material.WRITTEN_BOOK);
            var meta = (BookMeta) paper.getItemMeta();
            meta.setAuthor("OnecraftMC");
            meta.setTitle("世界新聞");
            for (String article : issues) meta.addPages(Component.text(article));
            paper.setItemMeta(meta);
            player.openBook(paper);
        }
    }

    private record Flag(DyeColor base, List<Pattern> patterns) {
        static Flag parse(String spec) {
            String[] fields = spec.toUpperCase(Locale.ROOT).split(" ");
            if (fields.length > 7) throw new IllegalArgumentException();
            List<Pattern> list = new ArrayList<>();
            for (int i = 1; i < fields.length; i++) {
                String[] layer = fields[i].split(":", -1);
                PatternType type = SHAPES.get(layer[0].toLowerCase(Locale.ROOT));
                if (layer.length != 2 || type == null) throw new IllegalArgumentException();
                list.add(new Pattern(DyeColor.valueOf(layer[1]), type));
            }
            return new Flag(DyeColor.valueOf(fields[0]), list);
        }
    }

    private void flag(Player player, String[] args) {
        Nation nation = TownyAPI.getInstance().getNation(player);
        if (nation == null) {
            player.sendMessage("先に国に所属してください。");
            return;
        }
        String key = "flags." + nation.getUUID();
        String current = getConfig().getString(key);
        if (args.length >= 2 && args[0].equalsIgnoreCase("set")) {
            if (!rules(nation, player.getUniqueId())) {
                player.sendMessage("国旗の変更は国王だけが行えます。");
                return;
            }
            String design = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).toLowerCase(Locale.ROOT);
            try { Flag.parse(design); }
            catch (IllegalArgumentException ex) {
                player.sendMessage("色・模様を確認してください。模様は6層までです。例 /ocflag set white circle:red");
                return;
            }
            getConfig().set(key, design);
            saveConfig();
            player.sendMessage("国旗を登録しました。地色と同じ無地の旗を1本持ち /ocflag copy");
            atlas.refresh();
        } else if (current != null && args.length == 1 && args[0].equalsIgnoreCase("copy")) {
            Flag flag = Flag.parse(current);
            ItemStack held = player.getInventory().getItemInMainHand();
            if (held.getType() != Material.valueOf(flag.base().name() + "_BANNER") || held.getAmount() != 1
                    || held.hasItemMeta()) {
                player.sendMessage("メインの手に " + flag.base() + " の無地・未加工の旗を1本だけ持ってください。");
                return;
            }
            ItemStack result = held.clone();
            var meta = (BannerMeta) result.getItemMeta();
            meta.setPatterns(flag.patterns());
            meta.displayName(Component.text(nation.getName() + " 国旗"));
            result.setItemMeta(meta);
            player.getInventory().setItemInMainHand(result);
            player.sendMessage("国旗が完成しました。");
        } else {
            player.sendMessage("国旗 ／ " + (current == null ? "未登録" : current)
                + "\n/ocflag set white circle:red ｜ /ocflag copy\n模様 ／ " + String.join(", ", SHAPES.keySet()));
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "occrown" -> crown.command(sender, args);
            case "ocideology" -> politics.command(sender, args);
            case "ocnews" -> newspaper(sender, args);
            case "ocweapons" -> arsenal.help(sender);
            case "ocland" -> {
                if (sender instanceof Player player) land.show(player);
                else sender.sendMessage("ゲーム内で実行してください。");
            }
            case "ocflag" -> {
                if (sender instanceof Player player) flag(player, args);
                else sender.sendMessage("ゲーム内で実行してください。");
            }
            case "ocatlas" -> sender.sendMessage("世界地図 ／ " + getConfig().getString("map-url",
                "サーバー本体で http://127.0.0.1:8080") + "\n領土と戦果の切替はレイヤーから。橙は包囲中です。");
            default -> { return false; }
        }
        return true;
    }
}
