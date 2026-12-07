package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.Currency;
import clre20.vaultBank.economy.Account;
import clre20.vaultBank.economy.Bank;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 管理一位玩家的餘額（27 格）：切換幣種，給予、扣除、設定（聊天室輸入金額），歸零要點兩下。 */
public final class EcoMenu extends Menu {

    private static final String PERMISSION = "vaultbank.admin.eco";
    private static final int INFO = 4;
    private static final int CURRENCY = 10;
    private static final int GIVE = 12;
    private static final int TAKE = 13;
    private static final int SET = 14;
    private static final int RESET = 16;
    private static final int BACK = 18;

    private final UUID target;
    private String currency;
    private boolean armed;

    EcoMenu(VaultBank plugin, Player viewer, UUID target, String currency) {
        super(plugin, viewer);
        this.target = target;
        this.currency = currency;
        Account a = plugin.bank().account(target);
        create(27, "gui.eco.title", "player", a == null ? "?" : a.name());
    }

    private Currency currency() {
        Currency c = currency == null ? null : plugin.config().currencies().enabled(currency);
        return c != null ? c : plugin.config().currencies().primary();
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(0, 27);
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
        Account a = plugin.bank().account(target);
        if (a == null) {
            return;
        }
        Currency c = currency();
        ItemStack info = button(Material.PLAYER_HEAD, "gui.eco.info", "player", a.name());
        ItemMeta meta = info.getItemMeta();
        List<Component> lore = new ArrayList<>();
        for (Currency x : plugin.config().currencies().allEnabled()) {
            lore.add(plugin.messages().item("gui.eco.balance-line", "currency", plugin.currencyName(x),
                    "balance", plugin.format(x, Bank.get(a, x))));
        }
        meta.lore(lore);
        info.setItemMeta(meta);
        inventory.setItem(INFO, info);
        String balance = plugin.format(c, Bank.get(a, c));
        inventory.setItem(CURRENCY, button(Material.EMERALD, "gui.eco.currency", "currency", plugin.currencyName(c),
                "balance", balance));
        inventory.setItem(GIVE, button(Material.LIME_DYE, "gui.eco.give", "currency", plugin.currencyName(c)));
        inventory.setItem(TAKE, button(Material.RED_DYE, "gui.eco.take", "currency", plugin.currencyName(c)));
        inventory.setItem(SET, button(Material.GOLD_INGOT, "gui.eco.set", "currency", plugin.currencyName(c)));
        inventory.setItem(RESET, armed
                ? button(Material.TNT, "gui.eco.reset-confirm", "currency", plugin.currencyName(c),
                        "balance", plugin.format(c, c.defaultBalance()))
                : button(Material.BARRIER, "gui.eco.reset", "currency", plugin.currencyName(c),
                        "balance", plugin.format(c, c.defaultBalance())));
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, PERMISSION)) {
            return;
        }
        if (slot == BACK) {
            if (allowed(player, AdminMenu.PERMISSION)) {
                new AdminMenu(plugin, player).open(player);
            }
            return;
        }
        Account a = plugin.bank().account(target);
        if (a == null) {
            return;
        }
        Currency c = currency();
        if (slot != RESET) {
            armed = false;
        }
        UUID id = player.getUniqueId();
        String cur = c.id();
        Runnable reopen = () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.hasPermission(PERMISSION)) {
                new EcoMenu(plugin, p, target, cur).open(p);
            }
        };
        switch (slot) {
            case CURRENCY -> {
                List<Currency> list = plugin.config().currencies().allEnabled();
                currency = list.get((list.indexOf(c) + 1) % list.size()).id();
                render();
            }
            case GIVE, TAKE, SET -> {
                String action = slot == GIVE ? "give" : slot == TAKE ? "take" : "set";
                plugin.chatInput().ask(player, "input.eco-amount", (pl, text) -> {
                    Account x = plugin.bank().account(target);
                    if (x != null && pl.hasPermission(PERMISSION)) {
                        plugin.actions().adminEco(pl, x, action, c, text);
                    }
                    reopen.run();
                }, reopen, "player", a.name(), "currency", plugin.currencyName(c),
                        "action", plugin.messages().plain("gui.eco.actions." + action));
            }
            case RESET -> {
                if (!armed) {
                    armed = true;
                    render();
                    return;
                }
                armed = false;
                plugin.actions().adminEco(player, a, "reset", c, null);
                render();
            }
            default -> {
            }
        }
    }
}
