package mc.onecraft;

import java.util.Locale;

public class IdeologyTest {
    public static void main(String[] args) {
        for (Ideology policy : Ideology.values()) {
            assert Ideology.parse(policy.label).orElseThrow() == policy;
            assert Ideology.parse(policy.name().toLowerCase(Locale.ROOT)).orElseThrow() == policy;
            assert Ideology.choices().contains(policy.label) == (policy != Ideology.NONE);
            if (policy != Ideology.EXTREMISM) assert policy.allows(500, 500, 5);
        }
        assert Ideology.parse("clear").orElseThrow() == Ideology.NONE;
        assert Ideology.parse("不明").isEmpty();
        assert Ideology.cap(0) == 5 && Ideology.cap(-1) == 5;
        assert Ideology.cap(8) == 8;
        Ideology restricted = Ideology.parse("過激主義").orElseThrow();
        assert restricted == Ideology.EXTREMISM;
        assert restricted.allows(5, 0, 5);
        assert !restricted.allows(6, 0, 5);
        assert restricted.allows(4, 1, 5);
        assert !restricted.allows(5, 1, 5);
        assert restricted.allows(3, 2, 5);
        assert !restricted.allows(3, 3, 5);
        assert restricted.allows(3, 3, 8);
        assert !restricted.allows(Integer.MAX_VALUE, 1, 5);
    }
}
