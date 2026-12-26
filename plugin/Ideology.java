package mc.onecraft;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

enum Ideology {
    DEMOCRACY("民主主義"),
    LIBERALISM("自由主義"),
    REPUBLICANISM("共和主義"),
    MONARCHISM("君主主義"),
    CAPITALISM("資本主義"),
    SOCIALISM("社会主義"),
    COMMUNISM("共産主義"),
    PACIFISM("平和主義"),
    EXTREMISM("過激主義"),
    NONE("未設定");

    static final int DEFAULT_CAP = 5;
    final String label;

    Ideology(String label) { this.label = label; }

    static Optional<Ideology> parse(String value) {
        if ("clear".equalsIgnoreCase(value)) return Optional.of(NONE);
        return Arrays.stream(values()).filter(i -> i.label.equals(value) ||
            i.name().equalsIgnoreCase(value)).findFirst();
    }

    static String choices() {
        return Arrays.stream(values()).filter(i -> i != NONE).map(i -> i.label)
            .collect(Collectors.joining("・"));
    }

    boolean allows(int population, int incoming, int limit) {
        return this != EXTREMISM || (long) population + incoming <= limit;
    }

    static int cap(int configured) {
        return configured > 0 ? configured : DEFAULT_CAP;
    }
}
