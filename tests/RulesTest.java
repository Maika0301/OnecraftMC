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
        int[] draws = new int[3];
        for (int i = 0; i < 3000; i++) {
            var size = LandPlan.Size.draw(random);
            draws[size.ordinal()]++;
            var plan = LandPlan.pick(size, 16, -310, 113, random);
            double distance = Math.hypot(plan.blockX() + 310, plan.blockZ() - 113);
            assert distance >= 512 && distance <= 8192;
            var cells = plan.plots(c -> true);
            assert cells.size() == new int[]{9,25,49}[size.ordinal()];
            assert new HashSet<>(cells).size() == plan.count();
            assert cells.contains(new Rules.Cell(plan.x(), plan.z()));
            var occupied = cells.get(random.nextInt(cells.size()));
            assert plan.plots(c -> !c.equals(occupied)).isEmpty();
            assert LandPlan.pick(size, 16, 0, 0, random).size() == plan.size();
        }
        for (int n : draws) assert n > 850 && n < 1150;
        System.out.println("Victory, newspaper, escaping, 200 claim layouts and 3000 land draws passed " + Arrays.toString(draws));
    }
}
