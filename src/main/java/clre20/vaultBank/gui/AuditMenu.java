package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.Currency;
import clre20.vaultBank.currency.Denomination;
import clre20.vaultBank.economy.Account;
import clre20.vaultBank.economy.Bank;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 流通量（54 格）：每個幣種一格，描述裡列出各面額的發行／回收／流通中、未兌現支票、有效金券、帳戶總額。
 * 有重置權限時，點幣種兩下重置該幣種，點「重置全部」兩下重置全部。支票統計在背景查詢，查完才開啟。
 */
public final class AuditMenu extends Menu {

    private static final int BACK = 45;
    private static final int RESET_ALL = 49;
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    private final Map<String, long[]> chequeStats;
    private final List<Currency> list;
    /** 各幣種的帳戶餘額合計（開啟時算一次，點按鈕重畫時不再掃描所有帳戶）。 */
    private final Map<String, BigDecimal> totals = new java.util.HashMap<>();
    /** 等待第二次點擊確認重置的格子（-1 = 沒有）。 */
    private int armed = -1;

    private AuditMenu(VaultBank plugin, Player viewer, Map<String, long[]> chequeStats) {
        super(plugin, viewer);
        this.chequeStats = chequeStats;
        List<Currency> all = plugin.config().currencies().allEnabled();
        this.list = all.subList(0, Math.min(all.size(), SLOTS.length));
        for (Account a : plugin.bank().all()) {
            for (Currency c : list) {
                totals.merge(c.id(), Bank.get(a, c), BigDecimal::add);
            }
        }
        create(54, "gui.audit.title");
    }

    public static void open(VaultBank plugin, Player viewer) {
        if (plugin.tooFast(viewer)) {
            return;
        }
        java.util.UUID id = viewer.getUniqueId();
        plugin.cheques().flushAsync();
        plugin.database().call(plugin.database()::chequeStatsByCurrency).thenAccept(stats ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && p.hasPermission("vaultbank.admin.audit")) {
                        new AuditMenu(plugin, p, stats).open(p);
                    }
                }));
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(0, 54);
        Player viewerPlayer = plugin.getServer().getPlayer(viewer);
        boolean canReset = viewerPlayer != null && viewerPlayer.hasPermission("vaultbank.admin.audit.reset");
        long now = System.currentTimeMillis();
        for (int i = 0; i < list.size(); i++) {
            inventory.setItem(SLOTS[i], currencyItem(list.get(i), now, canReset, armed == SLOTS[i]));
        }
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
        if (canReset) {
            inventory.setItem(RESET_ALL, armed == RESET_ALL
                    ? button(Material.TNT, "gui.audit.reset-all-confirm")
                    : button(Material.BARRIER, "gui.audit.reset-all"));
        }
    }

    private ItemStack currencyItem(Currency c, long now, boolean canReset, boolean confirm) {
        ItemStack item = button(confirm ? Material.TNT : Material.GOLD_BLOCK, "gui.audit.currency",
                "currency", plugin.currencyName(c));
        List<Component> lore = new ArrayList<>();
        long outstandingValue = 0;
        boolean bad = false;
        for (Denomination d : c.denominations()) {
            long minted = plugin.circulation().minted(d);
            long redeemed = plugin.circulation().redeemed(d);
            long out = minted - redeemed;
            bad |= out < 0;
            outstandingValue += out * d.value();
            lore.add(plugin.messages().item(out < 0 ? "gui.audit.line-bad" : "gui.audit.line",
                    "money", plugin.format(c, BigDecimal.valueOf(d.value())),
                    "minted", minted, "redeemed", redeemed, "outstanding", out));
        }
        if (!c.denominations().isEmpty()) {
            lore.add(plugin.messages().item("gui.audit.money-total", "amount", plugin.format(c, BigDecimal.valueOf(outstandingValue))));
        }
        long[] cs = chequeStats.getOrDefault(c.id(), new long[]{0, 0});
        lore.add(plugin.messages().item("gui.audit.cheques", "count", cs[0], "amount", plugin.format(c, BigDecimal.valueOf(cs[1]))));
        lore.add(plugin.messages().item("gui.audit.vouchers",
                "amount", plugin.format(c, BigDecimal.valueOf(plugin.vouchers().outstanding(c, now)))));
        BigDecimal total = totals.getOrDefault(c.id(), BigDecimal.ZERO);
        lore.add(plugin.messages().item("gui.audit.accounts", "count", plugin.bank().size(), "amount", plugin.format(c, total)));
        if (canReset && !c.denominations().isEmpty()) {
            lore.addAll(plugin.messages().itemLore(confirm ? "gui.audit.reset-confirm-lore" : "gui.audit.reset-lore"));
        }
        ItemMeta meta = item.getItemMeta();
        meta.lore(lore);
        if (bad) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, "vaultbank.admin.audit")) {
            return;
        }
        if (slot == BACK) {
            if (allowed(player, AdminMenu.PERMISSION)) {
                new AdminMenu(plugin, player).open(player);
            }
            return;
        }
        int index = -1;
        for (int i = 0; i < list.size(); i++) {
            if (SLOTS[i] == slot) {
                index = i;
            }
        }
        if (slot != RESET_ALL && index < 0) {
            return;
        }
        if (!player.hasPermission("vaultbank.admin.audit.reset")) {
            return;
        }
        if (armed != slot) {
            armed = slot;
            render();
            return;
        }
        armed = -1;
        List<Denomination> reset = new ArrayList<>();
        String label;
        if (slot == RESET_ALL) {
            for (Currency c : plugin.config().currencies().all()) {
                reset.addAll(c.denominations());
            }
            label = plugin.messages().plain("audit.reset-all");
        } else {
            Currency c = list.get(index);
            reset.addAll(c.denominations());
            label = plugin.currencyName(c);
        }
        plugin.circulation().reset(reset);
        plugin.circulation().flushAsync();
        plugin.messages().send(player, "audit.reset-done", "target", label, "count", reset.size());
        plugin.getLogger().info(plugin.messages().console("audit-reset", "player", player.getName(), "target", label));
        render();
    }
}
