package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.Vouchers;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Locale;
import java.util.function.Consumer;

/** 選金券樣式（36 格，A～V 共 22 款）。點一款就套用並回到上一個畫面。 */
public final class VoucherStyleMenu extends Menu {

    private static final int BACK = 27;

    private final String current;
    private final Consumer<String> onPick;

    VoucherStyleMenu(VaultBank plugin, Player viewer, String current, Consumer<String> onPick) {
        super(plugin, viewer);
        this.current = Vouchers.validStyle(current);
        this.onPick = onPick;
        create(36, "gui.voucher-style.title");
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(27, 36);
        for (int i = 0; i < Vouchers.STYLES.size(); i++) {
            String s = Vouchers.STYLES.get(i);
            boolean selected = s.equals(current);
            ItemStack icon = MainMenu.icon(plugin, new NamespacedKey("vaultbank", "voucher_" + s),
                    selected ? "gui.voucher-style.selected" : "gui.voucher-style.entry", this,
                    "style", s.toUpperCase(Locale.ROOT),
                    "name", plugin.messages().plain("gui.voucher-style.names." + s));
            if (selected) {
                ItemMeta meta = icon.getItemMeta();
                meta.setEnchantmentGlintOverride(true);
                icon.setItemMeta(meta);
            }
            inventory.setItem(i, icon);
        }
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, VoucherListMenu.PERMISSION)) {
            return;
        }
        if (slot >= 0 && slot < Vouchers.STYLES.size()) {
            onPick.accept(Vouchers.STYLES.get(slot));
        } else if (slot == BACK) {
            onPick.accept(current);
        }
    }
}
