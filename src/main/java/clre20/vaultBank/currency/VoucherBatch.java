package clre20.vaultBank.currency;

import java.util.List;

/**
 * 一批金券。同一批的金券每張完全相同（可以疊加），兌現金額、到期日、作廢狀態都以這裡為準，物品上只有批號、版次與簽章。
 * 只在主執行緒修改；寫入資料庫時在主執行緒取快照。
 */
public final class VoucherBatch {

    /** 已作廢、已過期或發出的都兌現完了。 */
    public enum State { ACTIVE, VOIDED, EXPIRED }

    final String id;
    final String currency;
    final long amount;
    final long created;
    final String creator;
    final String creatorName;
    String name;
    List<String> description;
    String style;
    long issued;
    long redeemed;
    long expires;
    long voided;
    long updated;
    /** 版次：名稱、描述、樣式、到期日或狀態改變時加 1，物品上的版次不同就重畫。 */
    int rev;

    VoucherBatch(String id, String currency, long amount, long created, String creator, String creatorName,
                 String name, List<String> description, String style, long issued, long redeemed, long expires,
                 long voided, long updated, int rev) {
        this.id = id;
        this.currency = currency;
        this.amount = amount;
        this.created = created;
        this.creator = creator;
        this.creatorName = creatorName;
        this.name = name;
        this.description = List.copyOf(description);
        this.style = style;
        this.issued = issued;
        this.redeemed = redeemed;
        this.expires = expires;
        this.voided = voided;
        this.updated = updated;
        this.rev = rev;
    }

    /** 建立前的預覽（不會存檔）。 */
    public static VoucherBatch preview(String currency, long amount, String name, List<String> description,
                                       String style, long expires) {
        return new VoucherBatch("--------", currency, Math.max(0, amount), 0, "", "", name, description, style,
                0, 0, expires, 0, 0, 0);
    }

    public String id() { return id; }
    public String currency() { return currency; }
    public long amount() { return amount; }
    public long created() { return created; }
    public String creatorName() { return creatorName; }
    public String name() { return name; }
    public List<String> description() { return description; }
    public String style() { return style; }
    public long issued() { return issued; }
    public long redeemed() { return redeemed; }
    public long expires() { return expires; }
    public long voided() { return voided; }
    public int rev() { return rev; }

    /** 還沒兌現的張數（可能是負的：不會發生，兌現時已擋住）。 */
    public long remaining() {
        return issued - redeemed;
    }

    public State state(long now) {
        if (voided > 0) {
            return State.VOIDED;
        }
        if (expires > 0 && now >= expires) {
            return State.EXPIRED;
        }
        return State.ACTIVE;
    }
}
