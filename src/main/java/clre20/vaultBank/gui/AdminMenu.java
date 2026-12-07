package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.economy.Account;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;

/**
 * 管理員主選單（/vb admin，27 格）：金券、流通量、發放實體貨幣、管理餘額、交易紀錄、重新載入、檢查更新。
 * 沒有權限的按鈕不顯示；每次點擊都重新檢查權限。
 */
public final class AdminMenu extends Menu {

    public static final String PERMISSION = "vaultbank.admin.menu";

    static final int VOUCHERS = 10;
    static final int AUDIT = 11;
    static final int GIVE = 12;
    static final int ECO = 13;
    static final int LOG = 14;
    static final int RELOAD = 15;
    static final int VERSION = 16;
    static final int CLOSE = 26;

    public AdminMenu(VaultBank plugin, Player viewer) {
        super(plugin, viewer);
        create(27, "gui.admin.title");
    }

    @Override
    protected void render() {
        fill(0, 27);
        Player p = plugin.getServer().getPlayer(viewer);
        if (p == null) {
            return;
        }
        if (p.hasPermission("vaultbank.admin.voucher")) {
            inventory.setItem(VOUCHERS, MainMenu.icon(plugin, new NamespacedKey("vaultbank", "voucher_"
                    + plugin.config().voucherDefaultStyle()), "gui.admin.vouchers", this,
                    "count", plugin.vouchers().list().size()));
        }
        if (p.hasPermission("vaultbank.admin.audit")) {
            inventory.setItem(AUDIT, button(Material.SPYGLASS, "gui.admin.audit"));
        }
        if (p.hasPermission("vaultbank.admin.give")) {
            inventory.setItem(GIVE, MainMenu.icon(plugin, model("coin_50"), "gui.admin.give", this));
        }
        if (p.hasPermission("vaultbank.admin.eco")) {
            inventory.setItem(ECO, button(Material.GOLD_INGOT, "gui.admin.eco"));
        }
        if (p.hasPermission("vaultbank.log.others")) {
            inventory.setItem(LOG, button(Material.WRITABLE_BOOK, "gui.admin.log"));
        }
        if (p.hasPermission("vaultbank.reload")) {
            inventory.setItem(RELOAD, button(Material.REPEATER, "gui.admin.reload"));
        }
        if (p.hasPermission("vaultbank.version")) {
            inventory.setItem(VERSION, button(Material.COMPASS, "gui.admin.version",
                    "version", plugin.getPluginMeta().getVersion()));
        }
        inventory.setItem(CLOSE, button(Material.BARRIER, "gui.common.close"));
    }

    private NamespacedKey model(String denomId) {
        var d = plugin.config().currencies().denomination(denomId);
        return d == null ? new NamespacedKey("vaultbank", denomId) : plugin.appearance().model(d);
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (slot == CLOSE) {
            player.closeInventory();
            return;
        }
        if (!allowed(player, PERMISSION)) {
            return;
        }
        switch (slot) {
            case VOUCHERS -> {
                if (allowed(player, "vaultbank.admin.voucher")) {
                    new VoucherListMenu(plugin, player, 0).open(player);
                }
            }
            case AUDIT -> {
                if (allowed(player, "vaultbank.admin.audit")) {
                    AuditMenu.open(plugin, player);
                }
            }
            case GIVE -> {
                if (allowed(player, "vaultbank.admin.give")) {
                    new GiveMenu(plugin, player).open(player);
                }
            }
            case ECO -> {
                if (allowed(player, "vaultbank.admin.eco")) {
                    askPlayer(plugin, player, (pl, a) -> {
                        if (pl.hasPermission("vaultbank.admin.eco")) {
                            new EcoMenu(plugin, pl, a.id(), null).open(pl);
                        }
                    });
                }
            }
            case LOG -> {
                if (allowed(player, "vaultbank.log.others")) {
                    askPlayer(plugin, player, (pl, a) -> {
                        if (pl.hasPermission("vaultbank.log.others")) {
                            LogMenu.open(plugin, pl, a.id(), a.name(), 0, false, true);
                        }
                    });
                }
            }
            case RELOAD -> {
                if (allowed(player, "vaultbank.reload")) {
                    plugin.reload();
                    plugin.messages().send(player, "reload.done", "config", plugin.config().lastFilled(),
                            "messages", plugin.messages().lastFilled());
                    render();
                }
            }
            case VERSION -> {
                if (allowed(player, "vaultbank.version")) {
                    player.closeInventory();
                    plugin.updateNotifier().showTo(player);
                }
            }
            default -> {
            }
        }
    }

    /** 在聊天室輸入玩家名稱，找到帳戶後執行；取消或找不到時回到管理員選單。 */
    static void askPlayer(VaultBank plugin, Player player, java.util.function.BiConsumer<Player, Account> then) {
        java.util.UUID id = player.getUniqueId();
        plugin.chatInput().ask(player, "input.admin-player", (pl, text) -> {
            if (!pl.hasPermission(PERMISSION)) {
                return;
            }
            Account a = plugin.actions().findAccount(pl, text.trim());
            if (a == null) {
                new AdminMenu(plugin, pl).open(pl);
                return;
            }
            then.accept(pl, a);
        }, () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.hasPermission(PERMISSION)) {
                new AdminMenu(plugin, p).open(p);
            }
        });
    }
}
