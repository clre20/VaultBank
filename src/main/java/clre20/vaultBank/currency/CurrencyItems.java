package clre20.vaultBank.currency;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.util.Money;
import clre20.vaultBank.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 實體貨幣與支票的物品。
 * <ul>
 *   <li>底層物品是試煉鑰匙：沒有合成配方、村民不收、只能開「指定同一把鑰匙」的寶庫，所以不會被拿去做別的事。</li>
 *   <li>外觀用 item_model 指到 vaultbank:&lt;id&gt;（材質包）；沒有提供模型或圖片的面額用原版物品外觀（minecraft:&lt;物品&gt;）。</li>
 *   <li>同面額、同輪次的貨幣每一枚完全相同（只有面額＋輪次＋簽章），可以堆疊，交易插件也視為同一個物品。
 *       輪次見 {@link Circulation}：提取的貨幣標上目前輪次，管理員發放的標成不記錄；第 0 輪不寫輪次（與 1.1.x 的貨幣相同）。</li>
 *   <li>支票每張有唯一序號，簽章包含序號與金額。</li>
 * </ul>
 */
public final class CurrencyItems {

    public static final Material BASE = Material.TRIAL_KEY;

    /** UNKNOWN：簽章正確，但面額或幣種已不在設定裡。 */
    public enum Kind { NONE, MONEY, CHEQUE, VOUCHER, FORGED, UNKNOWN }

    /**
     * 辨識結果。MONEY 時 denomination、epoch 有值；CHEQUE 時 serial、amount、currency 有值；
     * VOUCHER 時 serial 是批號、epoch 是物品上的版次（批次已刪除時 currency 為 null）。
     */
    public record Identified(Kind kind, Denomination denomination, String serial, long amount, Currency currency, long epoch) {
        static final Identified NONE = new Identified(Kind.NONE, null, null, 0, null, 0);
        static final Identified FORGED = new Identified(Kind.FORGED, null, null, 0, null, 0);
        static final Identified UNKNOWN = new Identified(Kind.UNKNOWN, null, null, 0, null, 0);

        public boolean ours() {
            return kind != Kind.NONE;
        }
    }

    private final VaultBank plugin;
    private final Signer signer;
    private final NamespacedKey kindKey;
    private final NamespacedKey denomKey;
    private final NamespacedKey serialKey;
    private final NamespacedKey amountKey;
    private final NamespacedKey currencyKey;
    private final NamespacedKey sigKey;
    private final NamespacedKey epochKey;
    private final NamespacedKey batchKey;
    private final NamespacedKey revKey;
    private final Map<String, String> moneySigs = new ConcurrentHashMap<>();
    private volatile Map<String, ItemStack> prototypes = Map.of();
    /** 第 0 輪以外的原型（面額 id|輪次），用到才產生，重載時清空。 */
    private final Map<String, ItemStack> variants = new ConcurrentHashMap<>();

    public CurrencyItems(VaultBank plugin, Signer signer) {
        this.plugin = plugin;
        this.signer = signer;
        this.kindKey = new NamespacedKey(plugin, "kind");
        this.denomKey = new NamespacedKey(plugin, "denom");
        this.serialKey = new NamespacedKey(plugin, "serial");
        this.amountKey = new NamespacedKey(plugin, "amount");
        this.currencyKey = new NamespacedKey(plugin, "currency");
        this.sigKey = new NamespacedKey(plugin, "sig");
        this.epochKey = new NamespacedKey(plugin, "epoch");
        this.batchKey = new NamespacedKey(plugin, "batch");
        this.revKey = new NamespacedKey(plugin, "rev");
    }

    /** 貨幣簽章：第 0 輪沿用 1.1.x 的格式（舊貨幣繼續有效），其他輪次把輪次也簽進去。 */
    private String moneySig(String denomId, long epoch) {
        String data = epoch == 0 ? "money|" + denomId : "money|" + denomId + "|" + epoch;
        return moneySigs.computeIfAbsent(data, signer::sign);
    }

    /** 支票簽章：主貨幣沿用 1.0.x 的格式（舊支票繼續有效），其他幣種把幣種也簽進去。 */
    private String chequeData(String serial, long amount, String currency) {
        return Currency.PRIMARY.equals(currency)
                ? "cheque|" + serial + "|" + amount
                : "cheque|" + serial + "|" + amount + "|" + currency;
    }

    /** 重新產生原型（config／messages.yml 重載後名稱、描述、外觀會變）。 */
    public void rebuild() {
        Map<String, ItemStack> out = new HashMap<>();
        for (Denomination d : plugin.config().currencies().denominations()) {
            ItemStack item = new ItemStack(BASE);
            ItemMeta meta = item.getItemMeta();
            String key = plugin.messages().has("items." + d.id() + ".name") ? "items." + d.id() : "items.generic-money";
            meta.itemName(plugin.messages().item(key + ".name", "value", d.value(),
                    "currency", plugin.currencyName(d.currency())));
            meta.lore(plugin.messages().itemLore(key + ".lore", "value", d.value(),
                    "currency", plugin.currencyName(d.currency())));
            meta.setItemModel(plugin.appearance().model(d));
            meta.setEnchantmentGlintOverride(false);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(kindKey, PersistentDataType.STRING, "money");
            pdc.set(denomKey, PersistentDataType.STRING, d.id());
            pdc.set(sigKey, PersistentDataType.STRING, moneySig(d.id(), 0));
            item.setItemMeta(meta);
            out.put(d.id(), item);
        }
        prototypes = Map.copyOf(out);
        variants.clear();
    }

    /**
     * 一個貨幣物品（複本）。
     *
     * @param epoch 輪次：提取用 {@link Circulation#epoch}，管理員發放用 {@link Circulation#UNTRACKED}
     */
    public ItemStack money(Denomination d, int amount, long epoch) {
        ItemStack base = prototypes.get(d.id());
        ItemStack item = epoch == 0 ? base.clone() : variants.computeIfAbsent(d.id() + "|" + epoch, k -> {
            ItemStack v = base.clone();
            ItemMeta meta = v.getItemMeta();
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(epochKey, PersistentDataType.LONG, epoch);
            pdc.set(sigKey, PersistentDataType.STRING, moneySig(d.id(), epoch));
            v.setItemMeta(meta);
            return v;
        }).clone();
        item.setAmount(Math.max(1, Math.min(amount, item.getMaxStackSize())));
        return item;
    }

    public int maxStack(Denomination d) {
        return prototypes.get(d.id()).getMaxStackSize();
    }

    public ItemStack cheque(String serial, long amount, String issuerName, long issuedAt, Currency currency) {
        ItemStack item = new ItemStack(BASE);
        ItemMeta meta = item.getItemMeta();
        String date;
        try {
            date = new SimpleDateFormat(plugin.messages().raw("items.cheque.date-format")).format(new Date(issuedAt));
        } catch (IllegalArgumentException e) {
            date = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(issuedAt));
        }
        String amountText = Money.format(BigDecimal.valueOf(amount), 0);
        String money = plugin.format(currency, BigDecimal.valueOf(amount));
        meta.itemName(plugin.messages().item("items.cheque.name", "amount", amountText, "money", money,
                "currency", plugin.currencyName(currency)));
        meta.lore(plugin.messages().itemLore("items.cheque.lore",
                "amount", amountText, "money", money, "currency", plugin.currencyName(currency),
                "issuer", issuerName, "date", date, "serial", serial));
        meta.setItemModel(new NamespacedKey("vaultbank", "cheque"));
        meta.setEnchantmentGlintOverride(false);
        meta.setMaxStackSize(1);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(kindKey, PersistentDataType.STRING, "cheque");
        pdc.set(serialKey, PersistentDataType.STRING, serial);
        pdc.set(amountKey, PersistentDataType.LONG, amount);
        if (!currency.primary()) {
            pdc.set(currencyKey, PersistentDataType.STRING, currency.id());
        }
        pdc.set(sigKey, PersistentDataType.STRING, signer.sign(chequeData(serial, amount, currency.id())));
        item.setItemMeta(meta);
        return item;
    }

    // ---------- 金券 ----------

    /** 金券簽章只包含批號：金額、幣種、到期日都以伺服器上的批次資料為準。 */
    private static String voucherData(String batch) {
        return "voucher|" + batch;
    }

    /** 一疊金券（同批、同版次的每張完全相同，可以疊加）。 */
    public ItemStack voucher(VoucherBatch b, int amount) {
        ItemStack item = new ItemStack(BASE);
        ItemMeta meta = item.getItemMeta();
        applyVoucher(meta, b);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(kindKey, PersistentDataType.STRING, "voucher");
        pdc.set(batchKey, PersistentDataType.STRING, b.id());
        pdc.set(sigKey, PersistentDataType.STRING, signer.sign(voucherData(b.id())));
        item.setItemMeta(meta);
        item.setAmount(Math.max(1, Math.min(amount, item.getMaxStackSize())));
        return item;
    }

    /** 名稱、描述、外觀與版次（不動簽章）。 */
    private void applyVoucher(ItemMeta meta, VoucherBatch b) {
        Currency cur = plugin.config().currencies().get(b.currency());
        String money = cur == null ? b.amount() + " " + b.currency() : plugin.format(cur, BigDecimal.valueOf(b.amount()));
        String currencyName = cur == null ? b.currency() : plugin.currencyName(cur);
        Object[] vars = {"money", money, "currency", currencyName, "batch", b.id(), "expires", expiresText(b.expires()),
                "remaining", b.remaining()};
        meta.itemName(b.name().isEmpty() ? plugin.messages().item("items.voucher.name", vars) : Text.item(b.name()));
        List<Component> lore = new ArrayList<>();
        String status = switch (b.state(System.currentTimeMillis())) {
            case VOIDED -> plugin.messages().raw("items.voucher.status-voided");
            case EXPIRED -> plugin.messages().raw("items.voucher.status-expired");
            default -> "";
        };
        String prefix = plugin.messages().raw("items.voucher.description-color");
        for (String line : plugin.messages().rawList("items.voucher.lore")) {
            if (line.trim().equals("{description}")) {
                for (String d : b.description()) {
                    lore.add(Text.item(prefix + d));
                }
            } else if (line.trim().equals("{status}")) {
                if (!status.isEmpty()) {
                    lore.add(Text.item(status, vars));
                }
            } else {
                lore.add(Text.item(line, vars));
            }
        }
        meta.lore(lore);
        meta.setItemModel(new NamespacedKey("vaultbank", "voucher_" + Vouchers.validStyle(b.style())));
        meta.setEnchantmentGlintOverride(false);
        meta.getPersistentDataContainer().set(revKey, PersistentDataType.INTEGER, b.rev());
    }

    /** 介面用的金券圖示：外觀、名稱、描述和真的一樣，但沒有簽章與批號，不是能兌現的金券。 */
    public ItemStack voucherIcon(VoucherBatch b) {
        ItemStack item = new ItemStack(BASE);
        ItemMeta meta = item.getItemMeta();
        applyVoucher(meta, b);
        meta.getPersistentDataContainer().remove(revKey);
        item.setItemMeta(meta);
        return item;
    }

    public String expiresText(long expires) {
        if (expires <= 0) {
            return plugin.messages().plain("items.voucher.never");
        }
        try {
            return new SimpleDateFormat(plugin.messages().raw("items.voucher.date-format")).format(new Date(expires));
        } catch (IllegalArgumentException e) {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(expires));
        }
    }

    /**
     * 金券的版次和批次不同時（管理員改了名稱、描述、樣式、到期日或作廢）重畫外觀。
     * 不是金券、簽章不對、批次已刪除或已是最新時回傳 null；呼叫端把回傳的物品放回原位。
     */
    public ItemStack refreshVoucher(ItemStack item) {
        if (item == null || item.getType() != BASE || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (!"voucher".equals(pdc.get(kindKey, PersistentDataType.STRING))) {
            return null;
        }
        String batch = pdc.get(batchKey, PersistentDataType.STRING);
        VoucherBatch b = batch == null ? null : plugin.vouchers().get(batch);
        if (b == null || !b.id().equals(batch)) {
            return null;
        }
        Integer rev = pdc.has(revKey, PersistentDataType.INTEGER) ? pdc.get(revKey, PersistentDataType.INTEGER) : null;
        if (rev != null && rev == b.rev()) {
            return null;
        }
        String sig = pdc.get(sigKey, PersistentDataType.STRING);
        if (sig == null || sig.length() > 64 || !signer.verify(voucherData(batch), sig)) {
            return null; // 偽造的不重畫，免得變得和真的一樣
        }
        applyVoucher(meta, b);
        ItemStack out = item.clone();
        out.setItemMeta(meta);
        return out;
    }

    /** 辨識物品；先用材質快速過濾，一般物品幾乎不花時間。 */
    public Identified identify(ItemStack item) {
        if (item == null || item.getType() != BASE || !item.hasItemMeta()) {
            return Identified.NONE;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String kind = pdc.get(kindKey, PersistentDataType.STRING);
        if (kind == null) {
            return Identified.NONE;
        }
        String sig = pdc.get(sigKey, PersistentDataType.STRING);
        if (sig == null || sig.length() > 64) {
            return Identified.FORGED;
        }
        if (kind.equals("money")) {
            String denomId = pdc.getOrDefault(denomKey, PersistentDataType.STRING, "");
            // 輪次標籤型別不對當成偽造（get 型別不符會丟例外）
            Long epoch = pdc.has(epochKey, PersistentDataType.LONG) ? pdc.get(epochKey, PersistentDataType.LONG)
                    : pdc.has(epochKey) ? null : Long.valueOf(0);
            if (denomId.isEmpty() || denomId.length() > 32 || epoch == null || !MessageDigest.isEqual(
                    sign(denomId, epoch).getBytes(StandardCharsets.US_ASCII), sig.getBytes(StandardCharsets.US_ASCII))) {
                return Identified.FORGED;
            }
            Denomination d = plugin.config().currencies().denomination(denomId);
            if (d == null) {
                return Identified.UNKNOWN;
            }
            return new Identified(Kind.MONEY, d, null, 0, d.currency(), epoch);
        }
        if (kind.equals("cheque")) {
            String serial = pdc.get(serialKey, PersistentDataType.STRING);
            Long amount = pdc.get(amountKey, PersistentDataType.LONG);
            String cur = pdc.getOrDefault(currencyKey, PersistentDataType.STRING, Currency.PRIMARY);
            if (serial == null || amount == null || amount <= 0 || serial.length() > 32 || cur.length() > 16
                    || !signer.verify(chequeData(serial, amount, cur), sig)) {
                return Identified.FORGED;
            }
            Currency c = plugin.config().currencies().get(cur);
            if (c == null) {
                return Identified.UNKNOWN;
            }
            return new Identified(Kind.CHEQUE, null, serial, amount, c, 0);
        }
        if (kind.equals("voucher")) {
            String batch = pdc.get(batchKey, PersistentDataType.STRING);
            if (batch == null || !Vouchers.validId(batch) || !batch.equals(batch.toUpperCase(java.util.Locale.ROOT))
                    || !signer.verify(voucherData(batch), sig)) {
                return Identified.FORGED;
            }
            Integer rev = pdc.has(revKey, PersistentDataType.INTEGER) ? pdc.get(revKey, PersistentDataType.INTEGER) : null;
            VoucherBatch b = plugin.vouchers().get(batch);
            Currency c = b == null ? null : plugin.config().currencies().get(b.currency());
            return new Identified(Kind.VOUCHER, null, batch, b == null ? 0 : b.amount(), c, rev == null ? -1 : rev);
        }
        return Identified.FORGED;
    }

    /** 辨識用的簽章：設定裡有的面額、常見的輪次才走快取，其他（物品上的任意值）直接算，不讓快取被灌爆。 */
    private String sign(String denomId, long epoch) {
        boolean known = plugin.config().currencies().denomination(denomId) != null;
        if (known && (epoch == 0 || epoch == Circulation.UNTRACKED)) {
            return moneySig(denomId, epoch);
        }
        String data = epoch == 0 ? "money|" + denomId : "money|" + denomId + "|" + epoch;
        String cached = moneySigs.get(data);
        return cached != null ? cached : signer.sign(data);
    }

    /** 是否是本插件的物品（不驗簽章，給介面快速判斷能不能放進存入區）。 */
    public boolean isOurs(ItemStack item) {
        if (item == null || item.getType() != BASE || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(kindKey, PersistentDataType.STRING);
    }
}
