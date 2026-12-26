package mc.onecraft;

import java.util.*;

final class Rules {
    record Cell(int x, int z) {}
    record Strip(int x, int end, int z) {}
    record Win(String name, int rgb) {}

    // Coalesce adjacent claims without painting gaps, including across X=0.
    static List<Strip> strips(List<Cell> cells) {
        cells.sort(Comparator.comparingInt(Cell::z).thenComparingInt(Cell::x));
        List<Strip> out = new ArrayList<>();
        int i = 0;
        while (i < cells.size()) {
            Cell start = cells.get(i++);
            int x = start.x();
            while (i < cells.size() && cells.get(i).z() == start.z() && cells.get(i).x() == x + 1) {
                x++;
                i++;
            }
            out.add(new Strip(start.x(), x + 1, start.z()));
        }
        return out;
    }

    static String winner(String side, String attack, String defense) {
        return switch (side) {
            case "ATTACKERS" -> attack;
            case "DEFENDERS" -> defense;
            default -> "";
        };
    }

    static String plain(String s) {
        return s.replaceAll("[\\p{Cc}\\p{Cf}§]", " ").strip();
    }

    static String html(String s) {
        return plain(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }

    static List<String> prepend(String article, List<String> previous) {
        List<String> next = new ArrayList<>();
        next.add(article);
        next.addAll(previous.subList(0, Math.min(49, previous.size())));
        return next;
    }
}
