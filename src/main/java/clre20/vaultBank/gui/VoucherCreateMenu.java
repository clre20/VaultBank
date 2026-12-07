package clre20.vaultBank.gui;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.currency.Currency;
import clre20.vaultBank.currency.VoucherBatch;
import clre20.vaultBank.currency.Vouchers;
import clre20.vaultBank.util.Money;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 建立金券批次（54 格）。設定好後按「確認建立」，金券直接放進自己的背包。 */
public final class VoucherCreateMenu extends Menu {

    /** 建立中的設定；換畫面（聊天室輸入、選樣式）時沿用同一個物件。 */
    static final class Draft {
        String name = "";
        List<String> description = List.of();
        String currency;
        long amount;
        int count;
        /** 0 永久、1 一天、2 七天、3 三十天、4 自訂（customExpires）。 */
        int expiryMode;
        long customExpires;
        String style;

        Draft(VaultBank plugin) {
            currency = plugin.config().currencies().primary().id();
            style = plugin.config().voucherDefaultStyle();
        }

        static final long[] PRESETS = {0, TimeUnit.DAYS.toMillis(1), TimeUnit.DAYS.toMillis(7), TimeUnit.DAYS.toMillis(30)};

        long expiresAt(long now) {
            if (expiryMode == 4) {
                return customExpires;
            }
            return expiryMode == 0 ? 0 : now + PRESETS[expiryMode];
        }
    }

    /** 單張面額上限（避免金額乘張數溢位）。 */
    static final long HARD_MAX_AMOUNT = 1_000_000_000_000L;
    /** 一批最多發出的總張數。 */
    public static final long MAX_ISSUED_TOTAL = 1_000_000L;

    private static final int NAME = 10;
    private static final int DESCRIPTION = 11;
    private static final int CURRENCY = 12;
    private static final int AMOUNT = 13;
    private static final int COUNT = 14;
    private static final int EXPIRY = 15;
    private static final int STYLE = 16;
    private static final int PREVIEW = 31;
    private static final int BACK = 45;
    private static final int CONFIRM = 49;

    private final Draft draft;

    VoucherCreateMenu(VaultBank plugin, Player viewer, Draft draft) {
        super(plugin, viewer);
        this.draft = draft;
        create(54, "gui.voucher-create.title");
    }

    private Currency currency() {
        Currency c = plugin.config().currencies().enabled(draft.currency);
        return c != null ? c : plugin.config().currencies().primary();
    }

    public static long maxAmountFor(VaultBank plugin, Currency c) {
        long cap = HARD_MAX_AMOUNT;
        BigDecimal max = c.maxBalance();
        if (max.compareTo(BigDecimal.valueOf(cap)) < 0) {
            cap = Math.max(1, max.longValue());
        }
        long configured = plugin.config().voucherMaxAmount();
        return configured > 0 ? Math.min(cap, configured) : cap;
    }

    private String expiryText(long now) {
        return switch (draft.expiryMode) {
            case 0 -> plugin.messages().plain("items.voucher.never");
            case 4 -> plugin.items().expiresText(draft.customExpires);
            default -> plugin.messages().plain("gui.voucher-create.expiry-preset." + draft.expiryMode);
        };
    }

    @Override
    protected void render() {
        inventory.clear();
        fill(0, 54);
        long now = System.currentTimeMillis();
        Currency c = currency();
        String money = plugin.format(c, BigDecimal.valueOf(draft.amount));
        String none = plugin.messages().plain("gui.voucher-create.not-set");
        inventory.setItem(NAME, button(Material.NAME_TAG, "gui.voucher-create.name",
                "value", draft.name.isEmpty() ? plugin.messages().plain("gui.voucher-create.default-name") : draft.name));
        inventory.setItem(DESCRIPTION, button(Material.WRITABLE_BOOK, "gui.voucher-create.description",
                "lines", draft.description.size()));
        inventory.setItem(CURRENCY, button(Material.EMERALD, "gui.voucher-create.currency",
                "currency", plugin.currencyName(c)));
        inventory.setItem(AMOUNT, button(Material.GOLD_INGOT, "gui.voucher-create.amount",
                "value", draft.amount > 0 ? money : none, "max", plugin.format(c, BigDecimal.valueOf(maxAmountFor(plugin, c)))));
        inventory.setItem(COUNT, button(Material.CHEST, "gui.voucher-create.count",
                "value", draft.count > 0 ? String.valueOf(draft.count) : none, "max", plugin.config().voucherMaxPerIssue()));
        inventory.setItem(EXPIRY, button(Material.CLOCK, "gui.voucher-create.expiry", "value", expiryText(now)));
        VoucherBatch preview = VoucherBatch.preview(c.id(), draft.amount, draft.name, draft.description, draft.style,
                draft.expiresAt(now));
        inventory.setItem(STYLE, withExtra(plugin.items().voucherIcon(preview), "gui.voucher-create.style-lore",
                "style", draft.style.toUpperCase(java.util.Locale.ROOT)));
        inventory.setItem(PREVIEW, withExtra(plugin.items().voucherIcon(preview), "gui.voucher-create.preview-lore"));
        inventory.setItem(BACK, button(Material.ARROW, "gui.common.back"));
        boolean ready = draft.amount > 0 && draft.count > 0;
        String total = plugin.format(c, BigDecimal.valueOf(draft.amount).multiply(BigDecimal.valueOf(draft.count)));
        inventory.setItem(CONFIRM, ready
                ? button(Material.LIME_CONCRETE, "gui.voucher-create.confirm", "count", draft.count, "money", money, "total", total)
                : button(Material.GRAY_CONCRETE, "gui.voucher-create.not-ready"));
    }

    @Override
    protected void onButton(Player player, int slot) {
        if (!allowed(player, VoucherListMenu.PERMISSION)) {
            return;
        }
        UUID id = player.getUniqueId();
        Runnable reopen = () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.hasPermission(VoucherListMenu.PERMISSION)) {
                new VoucherCreateMenu(plugin, p, draft).open(p);
            }
        };
        String reset = plugin.messages().plain("input.reset-word");
        switch (slot) {
            case NAME -> plugin.chatInput().ask(player, Vouchers.MAX_NAME, "input.voucher-name", (pl, text) -> {
                draft.name = text.equalsIgnoreCase(reset) ? "" : Vouchers.cleanName(text);
                reopen.run();
            }, reopen, "reset", reset, "max", Vouchers.MAX_NAME);
            case DESCRIPTION -> plugin.chatInput().ask(player, Vouchers.MAX_DESCRIPTION, "input.voucher-description",
                    (pl, text) -> {
                        draft.description = text.equalsIgnoreCase(reset) ? List.of() : Vouchers.splitLines(text);
                        reopen.run();
                    }, reopen, "reset", reset, "max", Vouchers.MAX_DESCRIPTION, "lines", Vouchers.MAX_LINES);
            case CURRENCY -> {
                List<Currency> list = plugin.config().currencies().allEnabled();
                int i = list.indexOf(currency());
                Currency next = list.get((i + 1) % list.size());
                draft.currency = next.id();
                draft.amount = Math.min(draft.amount, maxAmountFor(plugin, next));
                render();
            }
            case AMOUNT -> {
                Currency c = currency();
                long max = maxAmountFor(plugin, c);
                plugin.chatInput().ask(player, "input.voucher-amount", (pl, text) -> {
                    long v = Money.parseWhole(text, max);
                    if (v <= 0) {
                        plugin.messages().send(pl, "voucher.invalid-amount", "input", text,
                                "max", plugin.format(c, BigDecimal.valueOf(max)));
                    } else {
                        draft.amount = v;
                    }
                    reopen.run();
                }, reopen, "currency", plugin.currencyName(c));
            }
            case COUNT -> {
                int max = plugin.config().voucherMaxPerIssue();
                plugin.chatInput().ask(player, "input.voucher-count", (pl, text) -> {
                    long v = Money.parseWhole(text, max);
                    if (v <= 0) {
                        plugin.messages().send(pl, "voucher.invalid-count", "input", text, "max", max);
                    } else {
                        draft.count = (int) v;
                    }
                    reopen.run();
                }, reopen, "max", max);
            }
            case EXPIRY -> {
                if (draft.expiryMode < 3) {
                    draft.expiryMode++;
                    render();
                } else if (draft.expiryMode == 3) {
                    askExpiry(plugin, player, reopen, t -> {
                        draft.expiryMode = 4;
                        draft.customExpires = t;
                    });
                } else {
                    draft.expiryMode = 0;
                    render();
                }
            }
            case STYLE -> new VoucherStyleMenu(plugin, player, draft.style, style -> {
                draft.style = style;
                reopen.run();
            }).open(player);
            case BACK -> new VoucherListMenu(plugin, player, 0).open(player);
            case CONFIRM -> confirm(player);
            default -> {
            }
        }
    }

    /** 在聊天室輸入到期時間；格式錯誤時提示並回到原畫面。 */
    static void askExpiry(VaultBank plugin, Player player, Runnable reopen, java.util.function.LongConsumer then) {
        String never = plugin.messages().plain("input.never-word");
        plugin.chatInput().ask(player, "input.voucher-expiry", (pl, text) -> {
            long t = Vouchers.parseExpiry(text, never, System.currentTimeMillis());
            if (t < 0) {
                plugin.messages().send(pl, "voucher.invalid-expiry", "input", text);
            } else {
                then.accept(t);
            }
            reopen.run();
        }, reopen, "never", never);
    }

    private void confirm(Player player) {
        if (draft.amount <= 0 || draft.count <= 0 || plugin.tooFast(player)) {
            return;
        }
        Currency c = plugin.config().currencies().enabled(draft.currency);
        if (c == null) {
            plugin.messages().send(player, "error.currency-disabled", "currency", draft.currency);
            return;
        }
        if (draft.amount > maxAmountFor(plugin, c)) {
            plugin.messages().send(player, "voucher.invalid-amount", "input", draft.amount,
                    "max", plugin.format(c, BigDecimal.valueOf(maxAmountFor(plugin, c))));
            return;
        }
        long now = System.currentTimeMillis();
        long expires = draft.expiresAt(now);
        if (expires != 0 && expires <= now) {
            plugin.messages().send(player, "voucher.already-expired");
            return;
        }
        if (player.getInventory().firstEmpty() < 0) {
            plugin.messages().send(player, "error.no-space");
            return;
        }
        int count = Math.min(draft.count, plugin.config().voucherMaxPerIssue());
        VoucherBatch b = plugin.vouchers().create(player, c, draft.amount, draft.name, draft.description, draft.style, expires);
        int given = plugin.vouchers().issue(player, b, count);
        plugin.vouchers().flushAsync();
        plugin.persistAfterWithdraw(player);
        String money = plugin.format(c, BigDecimal.valueOf(b.amount()));
        plugin.messages().send(player, "voucher.created", "batch", b.id(), "count", given, "money", money);
        if (given < count) {
            plugin.messages().send(player, "voucher.partial", "count", given, "wanted", count);
        }
        new VoucherManageMenu(plugin, player, b.id(), 0).open(player);
    }
}
