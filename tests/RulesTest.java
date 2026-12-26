package mc.onecraft;

import java.util.*;

public class RulesTest {
    public static void main(String[] args) {
        assert Rules.winner("ATTACKERS", "赤", "青").equals("赤");
        assert Rules.winner("DEFENDERS", "赤", "青").equals("青");
        assert Rules.winner("NOBODY", "赤", "青").isEmpty();
        assert Rules.html("<abc>&\"'").equals("&lt;abc&gt;&amp;&quot;&#39;");
        assert Rules.plain("§事\n件").equals("事 件");
        List<String> list = new ArrayList<>();
        for (int i=0; i<100; i++) list = Rules.prepend("" + i, list);
        assert list.size() == 50 && list.get(0).equals("99") && list.get(49).equals("50");
        Random random = new Random(112);
        for (int round = 0; round < 200; round++) {
            Set<Rules.Cell> original = new HashSet<>();
            for (int i = 0; i < round; i++) original.add(new Rules.Cell(random.nextInt(30)-15, random.nextInt(10)-5));
            Set<Rules.Cell> rebuilt = new HashSet<>();
            for (var row : Rules.strips(new ArrayList<>(original))) {
                assert !original.contains(new Rules.Cell(row.end(),row.z()));
                for (int x=row.x(); x<row.end(); x++) assert rebuilt.add(new Rules.Cell(x,row.z()));
            }
            assert original.equals(rebuilt);
        }
        System.out.println("Victory, newspaper, escaping and 200 claim layouts passed");
    }
}
