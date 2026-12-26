package mc.onecraft;

import java.util.*;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

record LandPlan(Size size, int unit, int x, int z) {
    enum Size {
        SMALL("小", 3), MEDIUM("中", 5), LARGE("大", 7);

        final String title;
        final int side;
        Size(String title, int side) { this.title = title; this.side = side; }
        static Size draw(RandomGenerator random) { return values()[random.nextInt(values().length)]; }
    }

    // x,z are Towny plot coordinates. Choose a plot center 512–8192 blocks from spawn.
    static LandPlan pick(Size size, int unit, int sx, int sz, RandomGenerator random) {
        if (unit < 1 || unit > 512) throw new IllegalArgumentException("Towny plot size: " + unit);
        int span = 8192 / unit;
        while (true) {
            var plan = new LandPlan(size, unit, Math.floorDiv(sx, unit) + random.nextInt(-span, span+1),
                Math.floorDiv(sz, unit) + random.nextInt(-span, span+1));
            double distance = Math.hypot(plan.blockX() - sx, plan.blockZ() - sz);
            if (distance >= 512 && distance <= 8192) return plan;
        }
    }

    int blockX() { return x * unit + unit / 2; }
    int blockZ() { return z * unit + unit / 2; }
    int count() { return size.side * size.side; }
    String dimensions() { return size.title + " ／ " + size.side + "×" + size.side + " 区画"; }

    // One occupied plot disqualifies the whole site. Keep the originally drawn size.
    List<Rules.Cell> plots(Predicate<Rules.Cell> free) {
        int radius = size.side / 2;
        List<Rules.Cell> plots = new ArrayList<>(count());
        for (int dz = -radius; dz <= radius; dz++)
            for (int dx = -radius; dx <= radius; dx++) {
                var cell = new Rules.Cell(x + dx, z + dz);
                if (!free.test(cell)) return List.of();
                plots.add(cell);
            }
        return plots;
    }
}
