package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.Currency;
import clre20.vaultBank.currency.Denomination;
import clre20.vaultBank.util.Money;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 發放實體貨幣給自己（54 格）：點面額後在聊天室輸入數量。不扣款、不計入流通量（同 /vb give）。 */
public final class GiveMenu extends Menu {

    private static final int MAX_COUNT = 2304;
    private static final int BACK = 45;

    private final List<Denomination> list = new ArrayList<>();

    GiveMenu(VaultBank plugin, Player viewer) {
        super(plugin, viewer);
        for (Currency c : plugin.config().currencies().allEnabled()) {
            for (Denomination d : c.denominations()) {
                if (list.size() < 45) {
                    list.add(d);
                }
            }
        }
        create(54, "gui.give.title");
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(45, 54);
        for (int i = 0; i < list.size(); i++) {
            Denomination d = list.get(i);
            inventory.setItem(i, MainMenu.icon(plugin, plugin.appearance().model(d), "gui.give.entry", this,
                    "money", plugin.format(d.currency(), BigDecimal.valueOf(d.value())),
                    "currency", plugin.currencyName(d.currency()), "max", MAX_COUNT));
        }
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, "vaultbank.admin.give")) {
            return;
        }
        if (slot == BACK) {
            if (allowed(player, AdminMenu.PERMISSION)) {
                new AdminMenu(plugin, player).open(player);
            }
            return;
        }
        if (slot < 0 || slot >= list.size()) {
            return;
        }
        Denomination d = list.get(slot);
        UUID id = player.getUniqueId();
        Runnable reopen = () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.hasPermission("vaultbank.admin.give")) {
                new GiveMenu(plugin, p).open(p);
            }
        };
        String money = plugin.format(d.currency(), BigDecimal.valueOf(d.value()));
        plugin.chatInput().ask(player, "input.give-count", (pl, text) -> {
            if (!pl.hasPermission("vaultbank.admin.give")) {
                return;
            }
            long v = Money.parseWhole(text, MAX_COUNT);
            if (v <= 0) {
                plugin.messages().send(pl, "withdraw.invalid-count", "input", text, "max", MAX_COUNT);
            } else if (!plugin.tooFast(pl)) {
                plugin.teller().mint(pl, d, (int) v);
                plugin.messages().send(pl, "give.done", "player", pl.getName(), "value", d.value(), "count", v,
                        "money", money, "currency", plugin.currencyName(d.currency()));
            }
            reopen.run();
        }, reopen, "money", money, "max", MAX_COUNT);
    }
}
