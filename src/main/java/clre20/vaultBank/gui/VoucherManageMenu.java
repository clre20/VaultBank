package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.VoucherBatch;
import clre20.vaultBank.currency.Vouchers;
import clre20.vaultBank.util.Money;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * 單批金券管理（54 格）：改名稱、描述、到期日、樣式，再領取，整批作廢。
 * 改動後已發出的金券在玩家拿起來、打開容器或進服時自動更新外觀與描述。
 */
public final class VoucherManageMenu extends Menu {

    private static final int INFO = 4;
    private static final int NAME = 19;
    private static final int DESCRIPTION = 20;
    private static final int EXPIRY = 21;
    private static final int STYLE = 22;
    private static final int ISSUE = 24;
    private static final int VOID = 25;
    private static final int BACK = 45;

    private final String batchId;
    private final int listPage;
    private boolean armed;

    VoucherManageMenu(VaultBank plugin, Player viewer, String batchId, int listPage) {
        super(plugin, viewer);
        this.batchId = batchId;
        this.listPage = listPage;
        create(54, "gui.voucher-manage.title", "batch", batchId);
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(0, 54);
        VoucherBatch b = plugin.vouchers().get(batchId);
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
        if (b == null) {
            inventory.setItem(INFO, button(Material.BARRIER, "gui.voucher-manage.missing"));
            return;
        }
        long now = System.currentTimeMillis();
        VoucherBatch.State state = b.state(now);
        inventory.setItem(INFO, VoucherListMenu.entry(plugin, this, b, now, "gui.voucher-list.entry-info"));
        if (state == VoucherBatch.State.VOIDED) {
            inventory.setItem(VOID, button(Material.GRAY_DYE, "gui.voucher-manage.voided"));
            return;
        }
        inventory.setItem(NAME, button(Material.NAME_TAG, "gui.voucher-manage.name",
                "value", b.name().isEmpty() ? plugin.messages().plain("gui.voucher-create.default-name") : b.name()));
        inventory.setItem(DESCRIPTION, button(Material.WRITABLE_BOOK, "gui.voucher-manage.description",
                "lines", b.description().size()));
        inventory.setItem(EXPIRY, button(Material.CLOCK, "gui.voucher-manage.expiry",
                "value", plugin.items().expiresText(b.expires())));
        inventory.setItem(STYLE, withExtra(plugin.items().voucherIcon(b), "gui.voucher-create.style-lore",
                "style", b.style().toUpperCase(java.util.Locale.ROOT)));
        if (state == VoucherBatch.State.ACTIVE) {
            inventory.setItem(ISSUE, button(Material.CHEST, "gui.voucher-manage.issue",
                    "max", plugin.config().voucherMaxPerIssue()));
        } else {
            inventory.setItem(ISSUE, button(Material.GRAY_DYE, "gui.voucher-manage.issue-expired"));
        }
        inventory.setItem(VOID, armed
                ? button(Material.TNT, "gui.voucher-manage.void-confirm", "remaining", b.remaining())
                : button(Material.BARRIER, "gui.voucher-manage.void", "remaining", b.remaining()));
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, VoucherListMenu.PERMISSION)) {
            return;
        }
        if (slot == BACK) {
            new VoucherListMenu(plugin, player, listPage).open(player);
            return;
        }
        VoucherBatch b = plugin.vouchers().get(batchId);
        if (b == null || b.state(System.currentTimeMillis()) == VoucherBatch.State.VOIDED) {
            return;
        }
        if (slot != VOID && armed) {
            armed = false;
        }
        UUID id = player.getUniqueId();
        Runnable reopen = () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.hasPermission(VoucherListMenu.PERMISSION)) {
                new VoucherManageMenu(plugin, p, batchId, listPage).open(p);
            }
        };
        String reset = plugin.messages().plain("input.reset-word");
        switch (slot) {
            case NAME -> plugin.chatInput().ask(player, Vouchers.MAX_NAME, "input.voucher-name", (pl, text) -> {
                VoucherBatch x = editable();
                if (x != null && pl.hasPermission(VoucherListMenu.PERMISSION)) {
                    plugin.vouchers().rename(x, text.equalsIgnoreCase(reset) ? "" : text);
                    plugin.messages().send(pl, "voucher.updated", "batch", batchId);
                }
                reopen.run();
            }, reopen, "reset", reset, "max", Vouchers.MAX_NAME);
            case DESCRIPTION -> plugin.chatInput().ask(player, Vouchers.MAX_DESCRIPTION, "input.voucher-description",
                    (pl, text) -> {
                        VoucherBatch x = editable();
                        if (x != null && pl.hasPermission(VoucherListMenu.PERMISSION)) {
                            plugin.vouchers().describe(x, text.equalsIgnoreCase(reset) ? List.of() : Vouchers.splitLines(text));
                            plugin.messages().send(pl, "voucher.updated", "batch", batchId);
                        }
                        reopen.run();
                    }, reopen, "reset", reset, "max", Vouchers.MAX_DESCRIPTION, "lines", Vouchers.MAX_LINES);
            case EXPIRY -> VoucherCreateMenu.askExpiry(plugin, player, reopen, t -> {
                VoucherBatch x = editable();
                Player pl = plugin.getServer().getPlayer(id);
                if (x != null && pl != null && pl.hasPermission(VoucherListMenu.PERMISSION)) {
                    plugin.vouchers().setExpires(x, t);
                    plugin.messages().send(pl, "voucher.updated", "batch", batchId);
                }
            });
            case STYLE -> new VoucherStyleMenu(plugin, player, b.style(), style -> {
                VoucherBatch x = editable();
                Player pl = plugin.getServer().getPlayer(id);
                if (x != null && pl != null && pl.hasPermission(VoucherListMenu.PERMISSION) && !style.equals(x.style())) {
                    plugin.vouchers().restyle(x, style);
                    plugin.messages().send(pl, "voucher.updated", "batch", batchId);
                }
                reopen.run();
            }).open(player);
            case ISSUE -> {
                if (b.state(System.currentTimeMillis()) != VoucherBatch.State.ACTIVE) {
                    return;
                }
                int max = plugin.config().voucherMaxPerIssue();
                plugin.chatInput().ask(player, "input.voucher-count", (pl, text) -> {
                    long v = Money.parseWhole(text, max);
                    VoucherBatch x = editable();
                    if (v <= 0) {
                        plugin.messages().send(pl, "voucher.invalid-count", "input", text, "max", max);
                    } else if (x != null && pl.hasPermission(VoucherListMenu.PERMISSION)) {
                        issue(pl, x, (int) v);
                    }
                    reopen.run();
                }, reopen, "max", max);
            }
            case VOID -> {
                if (!armed) {
                    armed = true;
                    render();
                    return;
                }
                armed = false;
                plugin.vouchers().voidBatch(b, player.getName());
                plugin.vouchers().flushAsync();
                plugin.messages().send(player, "voucher.voided", "batch", batchId, "remaining", b.remaining());
                render();
            }
            default -> {
                if (slot != VOID) {
                    render();
                }
            }
        }
    }

    /** 再領取：總發出張數有上限，放不下的不發。 */
    private void issue(Player player, VoucherBatch b, int count) {
        if (plugin.tooFast(player)) {
            return;
        }
        long room = VoucherCreateMenu.MAX_ISSUED_TOTAL - b.issued();
        if (room <= 0) {
            plugin.messages().send(player, "voucher.batch-full", "max", VoucherCreateMenu.MAX_ISSUED_TOTAL);
            return;
        }
        int want = (int) Math.min(count, room);
        int given = plugin.vouchers().issue(player, b, want);
        if (given <= 0) {
            plugin.messages().send(player, "error.no-space");
            return;
        }
        plugin.vouchers().flushAsync();
        plugin.persistAfterWithdraw(player);
        plugin.messages().send(player, "voucher.issued", "batch", b.id(), "count", given);
        if (given < want) {
            plugin.messages().send(player, "voucher.partial", "count", given, "wanted", want);
        }
    }

    /** 還存在且沒作廢的批次。 */
    private VoucherBatch editable() {
        VoucherBatch x = plugin.vouchers().get(batchId);
        return x == null || x.state(System.currentTimeMillis()) == VoucherBatch.State.VOIDED ? null : x;
    }
}
