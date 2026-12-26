package mc.onecraft;

import com.gmail.goosius.siegewar.SiegeWarAPI;
import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.TownySettings;
import com.palmergames.bukkit.towny.object.*;
import java.awt.Color;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.World;
import xyz.jpenilla.squaremap.api.*;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;

final class Atlas {
    private static final Key LAND = Key.of("onecraft.land");
    private static final Key RESULTS = Key.of("onecraft.victory");
    private static final Color AMBER = new Color(0xffae32);
    private final OnecraftWorld plugin;
    private final Map<MapWorld, Layers> maps = new HashMap<>();

    private record Area(int x, int z, int end, int size, Color color, String text, boolean result) {
        Marker marker() {
            var options = MarkerOptions.builder().stroke(true).strokeColor(color.darker())
                .strokeWeight(result ? 2 : 1).fill(true).fillColor(color)
                .fillOpacity(result ? 0.52 : 0.34).hoverTooltip(text).clickTooltip(text).build();
            return Marker.rectangle(Point.of(x * size, z * size), Point.of(end * size, (z + 1) * size))
                .markerOptions(options);
        }
    }

    private static final class Layers {
        final SimpleLayerProvider land = SimpleLayerProvider.builder("領土・占領地").showControls(true).zIndex(410).build();
        final SimpleLayerProvider results = SimpleLayerProvider.builder("攻城戦・直近の勝者").showControls(true).zIndex(420).build();
        final Map<Key, Area> previous = new HashMap<>();

        Layers(MapWorld world) {
            world.layerRegistry().register(LAND, land);
            world.layerRegistry().register(RESULTS, results);
        }

        void sync(Map<Key, Area> next) {
            previous.forEach((key, area) -> {
                if (!next.containsKey(key)) (area.result ? results : land).removeMarker(key);
            });
            next.forEach((key, area) -> {
                if (!area.equals(previous.get(key))) {
                    var layer = area.result ? results : land;
                    layer.removeMarker(key);
                    layer.addMarker(key, area.marker());
                }
            });
            previous.clear();
            previous.putAll(next);
        }
    }

    Atlas(OnecraftWorld plugin) { this.plugin = plugin; }

    void refresh() {
        Squaremap api = SquaremapProvider.get();
        maps.keySet().removeIf(w -> !api.mapWorlds().contains(w));
        int size = TownySettings.getTownBlockSize();
        for (World world : Bukkit.getWorlds()) {
            var map = api.getWorldIfEnabled(BukkitAdapter.worldIdentifier(world)).orElse(null);
            if (map == null) continue;
            var layers = maps.computeIfAbsent(map, Layers::new);
            var tw = TownyAPI.getInstance().getTownyWorld(world);
            Map<Key, Area> next = new HashMap<>();
            if (tw != null) for (Town town : TownyAPI.getInstance().getTowns()) {
                List<Rules.Cell> cells = new ArrayList<>();
                for (TownBlock block : town.getTownBlocksInWorld(tw))
                    cells.add(new Rules.Cell(block.getX(), block.getZ()));
                if (cells.isEmpty()) continue;
                Nation country = town.getNationOrNull();
                String state = country == null ? "独立都市" : Rules.html(country.getName())
                    + " ／ " + plugin.ideology(country);
                String label = "<b>" + Rules.html(town.getName()) + "</b> ／ " + state
                    + (town.isConquered() ? "（占領下）" : "");
                Color fill = plugin.color(country == null ? town : country);
                boolean war = SiegeWarAPI.hasActiveSiege(town);
                Rules.Win win = plugin.lastWin(town);
                for (var row : Rules.strips(cells)) {
                    String id = town.getUUID() + "." + row.x() + "." + row.z();
                    next.put(Key.of("l." + id), new Area(row.x(), row.z(), row.end(), size, fill, label, false));
                    if (!war && win == null) continue;
                    String note = war ? "包囲中" : "前回の勝者 ／ " + Rules.html(win.name());
                    Color tint = war ? AMBER : new Color(win.rgb());
                    next.put(Key.of("r." + id), new Area(row.x(), row.z(), row.end(), size,
                        tint, label + "<br>" + note, true));
                }
            }
            layers.sync(next);
        }
    }

    void close() {
        for (MapWorld world : maps.keySet()) {
            var registry = world.layerRegistry();
            if (registry.hasEntry(LAND)) registry.unregister(LAND);
            if (registry.hasEntry(RESULTS)) registry.unregister(RESULTS);
        }
        maps.clear();
    }
}
