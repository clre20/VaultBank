package clre20.vaultBank.currency;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.storage.Database;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 金券：管理員發行、不扣任何人的錢、不計入流通量。一批一個批號，同批的金券可以疊加；
 * 每批記錄發出幾張、兌現幾張，兌現超過發出的張數（有人複製）時拒收並警告。
 * <p>
 * 批次全部放在記憶體（主執行緒讀寫），有變動時標記，跟帳戶一起批次寫入資料庫。
 */
public final class Vouchers {

    /** 樣式 a～v（材質包裡的 vaultbank:voucher_&lt;樣式&gt;）。 */
    public static final List<String> STYLES = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k",
            "l", "m", "n", "o", "p", "q", "r", "s", "t", "u", "v");

    public static final int MAX_NAME = 48;
    public static final int MAX_DESCRIPTION = 240;
    public static final int MAX_LINES = 6;
    private static final Pattern BATCH_ID = Pattern.compile("[0-9A-Z]{8}");
    private static final Pattern DURATION = Pattern.compile("(\\d{1,5})\\s*([mhdw])");
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final long MAX_EXPIRY_MS = TimeUnit.DAYS.toMillis(3650);

    private final VaultBank plugin;
    private final Database db;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, VoucherBatch> batches = new LinkedHashMap<>();
    private final Set<String> dirty = new HashSet<>();
    private final Set<String> deleted = new HashSet<>();
    /** 同一批 10 分鐘內只警告一次（避免有人一直存複製品洗頻）。 */
    private final Map<String, Long> lastAlert = new java.util.HashMap<>();

    public Vouchers(VaultBank plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void load() throws Exception {
        for (VoucherBatch b : db.call(db::loadVouchers).get()) {
            batches.put(b.id, b);
        }
    }

    // ---------- 查詢 ----------

    public VoucherBatch get(String id) {
        return id == null ? null : batches.get(id.toUpperCase(Locale.ROOT));
    }

    /** 新的在前。 */
    public List<VoucherBatch> list() {
        List<VoucherBatch> out = new ArrayList<>(batches.values());
        out.sort(Comparator.comparingLong(VoucherBatch::created).reversed());
        return out;
    }

    public Collection<String> ids() {
        return batches.keySet();
    }

    /** 某幣種還能兌現的金券總額（有效批次的剩餘張數 × 面額）。 */
    public long outstanding(Currency c, long now) {
        long sum = 0;
        for (VoucherBatch b : batches.values()) {
            if (b.currency.equals(c.id()) && b.state(now) == VoucherBatch.State.ACTIVE && b.remaining() > 0) {
                sum += b.remaining() * b.amount;
            }
        }
        return sum;
    }

    // ---------- 發行與修改（主執行緒） ----------

    /** 建立新批次（還沒發出任何一張）。 */
    public VoucherBatch create(Player creator, Currency currency, long amount, String name, List<String> description,
                               String style, long expires) {
        String id;
        do {
            id = newId();
        } while (batches.containsKey(id));
        long now = System.currentTimeMillis();
        VoucherBatch b = new VoucherBatch(id, currency.id(), amount, now, creator.getUniqueId().toString(),
                creator.getName(), cleanName(name), cleanLines(description), validStyle(style), 0, 0, expires, 0, now, 1);
        batches.put(id, b);
        markDirty(b);
        plugin.getLogger().info(plugin.messages().console("voucher-created", "player", creator.getName(), "batch", id,
                "amount", plugin.format(currency, java.math.BigDecimal.valueOf(amount))));
        return b;
    }

    /**
     * 發出 count 張給玩家（只放進主背包，放不下的不發也不計數）。回傳實際發出的張數。
     */
    public int issue(Player player, VoucherBatch b, int count) {
        if (count <= 0 || b.state(System.currentTimeMillis()) != VoucherBatch.State.ACTIVE) {
            return 0;
        }
        ItemStack proto = plugin.items().voucher(b, 1);
        int max = proto.getMaxStackSize();
        int room = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (s == null || s.getType().isAir()) {
                room += max;
            } else if (s.isSimilar(proto)) {
                room += Math.max(0, max - s.getAmount());
            }
            if (room >= count) {
                break;
            }
        }
        int give = Math.min(count, room);
        int left = give;
        int given = 0;
        while (left > 0) {
            int n = Math.min(left, max);
            int notAdded = 0;
            for (ItemStack rest : player.getInventory().addItem(plugin.items().voucher(b, n)).values()) {
                notAdded += rest.getAmount();
            }
            given += n - notAdded;
            left -= n;
            if (notAdded > 0) {
                break;
            }
        }
        if (given > 0) {
            b.issued += given;
            b.updated = System.currentTimeMillis();
            markDirty(b);
            plugin.getLogger().info(plugin.messages().console("voucher-issued", "player", player.getName(),
                    "batch", b.id, "count", given));
        }
        return given;
    }

    public void rename(VoucherBatch b, String name) {
        b.name = cleanName(name);
        changed(b);
    }

    public void describe(VoucherBatch b, List<String> lines) {
        b.description = cleanLines(lines);
        changed(b);
    }

    public void restyle(VoucherBatch b, String style) {
        b.style = validStyle(style);
        changed(b);
    }

    public void setExpires(VoucherBatch b, long expires) {
        b.expires = Math.max(0, expires);
        changed(b);
    }

    public void voidBatch(VoucherBatch b, String by) {
        if (b.voided > 0) {
            return;
        }
        b.voided = System.currentTimeMillis();
        changed(b);
        plugin.getLogger().info(plugin.messages().console("voucher-voided", "player", by, "batch", b.id,
                "remaining", b.remaining()));
    }

    /**
     * 兌現：最多兌現到發出的張數為止。回傳實際收下的張數（其餘是複製出來的）。
     * 呼叫前要先確認批次是 ACTIVE。
     */
    public long redeem(VoucherBatch b, long count) {
        long accept = Math.max(0, Math.min(count, b.remaining()));
        if (accept > 0) {
            b.redeemed += accept;
            b.updated = System.currentTimeMillis();
            markDirty(b);
        }
        return accept;
    }

    /** 撤銷兌現（入帳失敗時）。 */
    public void unredeem(VoucherBatch b, long count) {
        if (count > 0) {
            b.redeemed = Math.max(0, b.redeemed - count);
            markDirty(b);
        }
    }

    public boolean shouldAlert(String batch) {
        long now = System.currentTimeMillis();
        Long last = lastAlert.get(batch);
        if (last != null && now - last < TimeUnit.MINUTES.toMillis(10)) {
            return false;
        }
        lastAlert.put(batch, now);
        return true;
    }

    private void changed(VoucherBatch b) {
        b.rev++;
        b.updated = System.currentTimeMillis();
        markDirty(b);
    }

    private void markDirty(VoucherBatch b) {
        dirty.add(b.id);
    }

    /**
     * 刪除不能再兌現（作廢、過期或全部兌現完）且超過 retentionDays 天沒有變動的批次。主執行緒呼叫。
     */
    public void cleanup(int retentionDays) {
        if (retentionDays <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long cutoff = now - TimeUnit.DAYS.toMillis(retentionDays);
        List<String> purge = new ArrayList<>();
        for (VoucherBatch b : batches.values()) {
            boolean closed = b.state(now) != VoucherBatch.State.ACTIVE || (b.issued > 0 && b.remaining() <= 0);
            long last = Math.max(b.updated, Math.max(b.voided, b.expires));
            if (closed && last < cutoff) {
                purge.add(b.id);
            }
        }
        for (String id : purge) {
            batches.remove(id);
            dirty.remove(id);
            lastAlert.remove(id);
            deleted.add(id);
        }
        if (!purge.isEmpty()) {
            flushAsync();
        }
    }

    // ---------- 存檔 ----------

    /** 主執行緒取快照，I/O 執行緒寫入；失敗時重新標記。 */
    public void flushAsync() {
        if (dirty.isEmpty() && deleted.isEmpty()) {
            return;
        }
        List<Database.VoucherRow> rows = snapshot();
        List<String> del = new ArrayList<>(deleted);
        Set<String> ids = new HashSet<>(dirty);
        dirty.clear();
        deleted.clear();
        db.call(() -> {
            db.saveVouchers(rows, del);
            return null;
        }).exceptionally(t -> {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                for (String id : ids) {
                    if (batches.containsKey(id)) {
                        dirty.add(id);
                    }
                }
                deleted.addAll(del);
            });
            return null;
        });
    }

    public void flushSync() {
        if (dirty.isEmpty() && deleted.isEmpty()) {
            return;
        }
        List<Database.VoucherRow> rows = snapshot();
        List<String> del = new ArrayList<>(deleted);
        dirty.clear();
        deleted.clear();
        try {
            db.call(() -> {
                db.saveVouchers(rows, del);
                return null;
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // 已在 Database 記錄錯誤
        }
    }

    private List<Database.VoucherRow> snapshot() {
        List<Database.VoucherRow> rows = new ArrayList<>(dirty.size());
        for (String id : dirty) {
            VoucherBatch b = batches.get(id);
            if (b != null) {
                rows.add(new Database.VoucherRow(b.id, b.currency, b.amount, b.created, b.creator, b.creatorName,
                        b.name, String.join("\n", b.description), b.style, b.issued, b.redeemed, b.expires, b.voided,
                        b.updated, b.rev));
            }
        }
        return rows;
    }

    /** 從資料庫的一列還原（Database 呼叫）。格式不對的欄位用安全的預設值。 */
    public static VoucherBatch fromRow(Database.VoucherRow r) {
        List<String> lines = r.description() == null || r.description().isEmpty()
                ? List.of() : List.of(r.description().split("\n", -1));
        return new VoucherBatch(r.id(), r.currency(), r.amount(), r.created(), r.creator(), r.creatorName(),
                r.name() == null ? "" : r.name(), lines, validStyle(r.style()), r.issued(), r.redeemed(), r.expires(),
                r.voided(), r.updated(), r.rev());
    }

    // ---------- 輸入檢查 ----------

    public static boolean validId(String s) {
        return s != null && BATCH_ID.matcher(s.toUpperCase(Locale.ROOT)).matches();
    }

    public static String validStyle(String s) {
        String v = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        return STYLES.contains(v) ? v : STYLES.get(0);
    }

    public static String nextStyle(String s, int step) {
        int i = STYLES.indexOf(validStyle(s));
        int n = STYLES.size();
        return STYLES.get(((i + step) % n + n) % n);
    }

    /** 去掉控制字元與換行，限制長度。空字串 = 使用預設名稱。 */
    public static String cleanName(String s) {
        String v = strip(s).trim();
        return v.length() > MAX_NAME ? v.substring(0, MAX_NAME) : v;
    }

    /** 每行去掉控制字元，最多 MAX_LINES 行、合計 MAX_DESCRIPTION 字。 */
    public static List<String> cleanLines(List<String> lines) {
        List<String> out = new ArrayList<>();
        int total = 0;
        for (String l : lines) {
            if (out.size() >= MAX_LINES || total >= MAX_DESCRIPTION) {
                break;
            }
            String v = strip(l).trim();
            if (v.length() > MAX_DESCRIPTION - total) {
                v = v.substring(0, MAX_DESCRIPTION - total);
            }
            total += v.length();
            out.add(v);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    /** 管理員輸入的描述：用 | 分行。 */
    public static List<String> splitLines(String input) {
        return cleanLines(List.of(strip(input).split("\\|", -1)));
    }

    private static String strip(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length());
        s.codePoints().filter(cp -> !Character.isISOControl(cp) && Character.getType(cp) != Character.FORMAT)
                .forEach(b::appendCodePoint);
        return b.toString();
    }

    /**
     * 解析到期時間：「永久／never／0」= 不過期；「30d」「12h」「90m」「2w」= 從現在起算；
     * 「2026-12-31」= 那天結束；「2026-12-31 18:00」= 那個時間。回傳 0 = 不過期，-1 = 格式錯誤或已過去。
     */
    public static long parseExpiry(String input, String neverWord, long now) {
        String s = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.equals("0") || s.equals("never") || s.equals(neverWord.toLowerCase(Locale.ROOT))) {
            return 0;
        }
        Matcher m = DURATION.matcher(s);
        if (m.matches()) {
            long n = Long.parseLong(m.group(1));
            long unit = switch (m.group(2)) {
                case "m" -> TimeUnit.MINUTES.toMillis(1);
                case "h" -> TimeUnit.HOURS.toMillis(1);
                case "w" -> TimeUnit.DAYS.toMillis(7);
                default -> TimeUnit.DAYS.toMillis(1);
            };
            long ms = n * unit;
            return n <= 0 || ms > MAX_EXPIRY_MS ? -1 : now + ms;
        }
        try {
            long t;
            if (s.length() <= 10) {
                t = LocalDate.parse(s, DateTimeFormatter.ISO_LOCAL_DATE).plusDays(1).atStartOfDay(ZoneId.systemDefault())
                        .toInstant().toEpochMilli() - 1;
            } else {
                t = LocalDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")).atZone(ZoneId.systemDefault())
                        .toInstant().toEpochMilli();
            }
            return t <= now || t - now > MAX_EXPIRY_MS ? -1 : t;
        } catch (DateTimeParseException e) {
            return -1;
        }
    }

    private String newId() {
        char[] c = new char[8];
        for (int i = 0; i < c.length; i++) {
            c[i] = ALPHABET[random.nextInt(ALPHABET.length)];
        }
        return new String(c);
    }

    /** 建立批次的玩家 UUID（顯示用）。 */
    public static UUID creatorId(VoucherBatch b) {
        try {
            return UUID.fromString(b.creator);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
