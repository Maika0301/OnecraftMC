package mc.onecraft;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

final class Arsenal implements Listener {
    private final OnecraftWorld plugin;
    private final NamespacedKey weapon, blade, bow;

    Arsenal(OnecraftWorld plugin) {
        this.plugin = plugin;
        weapon = new NamespacedKey(plugin, "weapon");
        blade = new NamespacedKey(plugin, "gale");
        bow = new NamespacedKey(plugin, "beacon");
    }

    private ItemStack gear(Material type, String id, String title, Enchantment bonus) {
        ItemStack item = new ItemStack(type);
        var meta = item.getItemMeta();
        meta.displayName(Component.text(title));
        meta.addEnchant(bonus, 2, false);
        meta.getPersistentDataContainer().set(weapon, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    void install() {
        var sword = new ShapedRecipe(blade, gear(Material.IRON_SWORD, "gale", "疾風の剣", Enchantment.SHARPNESS))
            .shape(" A ", "GSG", " E ").setIngredient('A', Material.AMETHYST_SHARD)
            .setIngredient('G', Material.GOLD_INGOT).setIngredient('S', Material.IRON_SWORD)
            .setIngredient('E', Material.ENDER_PEARL);
        var longbow = new ShapedRecipe(bow, gear(Material.BOW, "beacon", "星灯りの弓", Enchantment.POWER))
            .shape(" A ", "LBL", " G ").setIngredient('A', Material.AMETHYST_SHARD)
            .setIngredient('B', Material.BOW).setIngredient('L', Material.GLOWSTONE_DUST)
            .setIngredient('G', Material.GOLD_INGOT);
        if (!plugin.getServer().addRecipe(sword) || !plugin.getServer().addRecipe(longbow))
            throw new IllegalStateException("OnecraftWorld の武器レシピを登録できません");
    }

    void close() {
        plugin.getServer().removeRecipe(blade);
        plugin.getServer().removeRecipe(bow);
    }

    private boolean is(ItemStack held, Material type, String id) {
        return held != null && held.getType() == type && held.hasItemMeta()
            && id.equals(held.getItemMeta().getPersistentDataContainer().get(weapon, PersistentDataType.STRING));
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void hit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)
                || !(event.getEntity() instanceof LivingEntity) || event.getFinalDamage() <= 0) return;
        if (is(attacker.getInventory().getItemInMainHand(), Material.IRON_SWORD, "gale"))
            attacker.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 0));
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void shoot(EntityShootBowEvent event) {
        if (event.getProjectile() instanceof Arrow arrow && is(event.getBow(), Material.BOW, "beacon"))
            arrow.addCustomEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0), false);
    }

    void help(CommandSender sender) {
        sender.sendMessage("§b疾風の剣 §f命中で2秒加速。中央に鉄の剣、左右に金インゴット、上にアメジストの欠片、下にエンダーパール。");
        sender.sendMessage("§e星灯りの弓 §f矢に発光を付与。中央に弓、左右にグロウストーンダスト、上にアメジストの欠片、下に金インゴット。");
    }
}
