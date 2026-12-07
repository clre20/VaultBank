package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.Currency;
import clre20.vaultBank.currency.VoucherBatch;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.List;

/** 金券總覽（54 格，每頁 45 批，新的在前）。 */
public final class VoucherListMenu extends Menu {

    public static final String PERMISSION = "vaultbank.admin.voucher";
    private static final int PER_PAGE = 45;
    private static final int BACK = 45;
    private static final int PREV = 48;
    private static final int INFO = 49;
    private static final int NEXT = 50;
    private static final int CREATE = 53;

    private final int page;
    private List<VoucherBatch> shown = List.of();

    public VoucherListMenu(VaultBank plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
        create(54, "gui.voucher-list.title");
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(45, 54);
        List<VoucherBatch> all = plugin.vouchers().list();
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.min(page, pages - 1);
        shown = all.subList(p * PER_PAGE, Math.min(all.size(), (p + 1) * PER_PAGE));
        long now = System.currentTimeMillis();
        for (int i = 0; i < shown.size(); i++) {
            inventory.setItem(i, entry(plugin, this, shown.get(i), now, "gui.voucher-list.entry-lore"));
        }
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
        if (p > 0) {
            inventory.setItem(PREV, button(Material.ARROW, "gui.common.prev"));
        }
        if (p + 1 < pages) {
            inventory.setItem(NEXT, button(Material.ARROW, "gui.common.next"));
        }
        inventory.setItem(INFO, button(Material.PAPER, "gui.voucher-list.info", "page", p + 1, "pages", pages,
                "count", all.size(), "days", plugin.config().voucherRetentionDays()));
        inventory.setItem(CREATE, button(Material.LIME_CONCRETE, "gui.voucher-list.create"));
    }

    /** 金券圖示加上統計（列表與單批管理共用）。 */
    static ItemStack entry(VaultBank plugin, Menu menu, VoucherBatch b, long now, String loreKey) {
        Currency c = plugin.currency(b.currency());
        String money = c == null ? String.valueOf(b.amount()) : plugin.format(c, BigDecimal.valueOf(b.amount()));
        String remainingValue = c == null ? String.valueOf(b.amount() * b.remaining())
                : plugin.format(c, BigDecimal.valueOf(b.amount()).multiply(BigDecimal.valueOf(b.remaining())));
        String state = plugin.messages().plain("gui.voucher-list.state." + switch (b.state(now)) {
            case VOIDED -> "voided";
            case EXPIRED -> "expired";
            default -> "active";
        });
        return menu.withExtra(plugin.items().voucherIcon(b), loreKey,
                "batch", b.id(), "money", money, "issued", b.issued(), "redeemed", b.redeemed(),
                "remaining", b.remaining(), "remaining-value", remainingValue, "state", state,
                "expires", plugin.items().expiresText(b.expires()), "creator", b.creatorName() == null ? "-" : b.creatorName(),
                "created", LogMenu.dateFormat(plugin).format(new java.util.Date(b.created())),
                "style", b.style().toUpperCase(java.util.Locale.ROOT));
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, PERMISSION)) {
            return;
        }
        if (slot >= 0 && slot < shown.size()) {
            new VoucherManageMenu(plugin, player, shown.get(slot).id(), page).open(player);
            return;
        }
        switch (slot) {
            case BACK -> {
                if (allowed(player, AdminMenu.PERMISSION)) {
                    new AdminMenu(plugin, player).open(player);
                }
            }
            case PREV -> new VoucherListMenu(plugin, player, page - 1).open(player);
            case NEXT -> new VoucherListMenu(plugin, player, page + 1).open(player);
            case CREATE -> new VoucherCreateMenu(plugin, player, new VoucherCreateMenu.Draft(plugin)).open(player);
            default -> {
            }
        }
    }
}
