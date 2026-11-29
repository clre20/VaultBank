package clre20.vaultBank.currency;

import clre20.vaultBank.VaultBank;
import clre20.vaultBank.storage.Database;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 流通量：每種面額發行（提取）與回收（存入）的數量，以面額 id 為鍵。
 * 回收超過發行代表有人複製了貨幣（例如利用複製漏洞），會警告管理員。
 * <p>
 * 只有「記錄中」的貨幣會算進來：提取時貨幣標上該面額目前的輪次，存入時輪次相同才算回收。
 * 管理員發放的貨幣標成 {@link #UNTRACKED}，重置後舊輪次的貨幣也一樣，都還能正常存入，只是不再計數。
 * 只存在記憶體，有變動時跟帳戶一起批次寫入。
 */
public final class Circulation {

    /** 不記錄的貨幣（管理員發放）。 */
    public static final long UNTRACKED = -1;

    private static final long ALERT_INTERVAL_MS = 10 * 60 * 1000L;

    /** 一個面額的計數；只在主執行緒修改，flush 時在主執行緒取快照。 */
    private static final class Counter {
        long epoch;
        long minted;
        long redeemed;
    }

    private final Database db;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();
    private final Map<String, Long> lastAlert = new HashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();

    public Circulation(VaultBank plugin, Database db) {
        this.db = db;
    }

    public void load() throws Exception {
        Map<String, long[]> rows = db.call(db::loadCirculation).get();
        for (Map.Entry<String, long[]> e : rows.entrySet()) {
            Counter c = new Counter();
            c.minted = e.getValue()[0];
            c.redeemed = e.getValue()[1];
            c.epoch = e.getValue()[2];
            counters.put(e.getKey(), c);
        }
    }

    private Counter of(Denomination d) {
        return counters.computeIfAbsent(d.id(), k -> new Counter());
    }

    /** 這個面額目前的輪次；提取的貨幣標上它。 */
    public long epoch(Denomination d) {
        return of(d).epoch;
    }

    /** 這枚貨幣（輪次 epoch）是否記錄中。 */
    public boolean tracked(Denomination d, long epoch) {
        return epoch != UNTRACKED && epoch == of(d).epoch;
    }

    public void minted(Denomination d, long count) {
        of(d).minted += count;
        dirty.set(true);
    }

    /** 記錄回收；回傳 true 表示回收已超過發行（可能有複製）。 */
    public boolean redeemed(Denomination d, long count) {
        Counter c = of(d);
        c.redeemed += count;
        dirty.set(true);
        return c.redeemed > c.minted;
    }

    public long minted(Denomination d) {
        return of(d).minted;
    }

    public long redeemed(Denomination d) {
        return of(d).redeemed;
    }

    /** 重置：發行與回收歸零並進入下一輪，之前提取的貨幣之後存入不再計數。只在主執行緒呼叫。 */
    public void reset(Collection<Denomination> list) {
        for (Denomination d : list) {
            Counter c = of(d);
            c.epoch++;
            c.minted = 0;
            c.redeemed = 0;
            lastAlert.remove(d.id());
        }
        if (!list.isEmpty()) {
            dirty.set(true);
        }
    }

    /** 同一面額 10 分鐘內只警告一次。只在主執行緒呼叫。 */
    public boolean shouldAlert(Denomination d) {
        long now = System.currentTimeMillis();
        Long last = lastAlert.get(d.id());
        if (last != null && now - last < ALERT_INTERVAL_MS) {
            return false;
        }
        lastAlert.put(d.id(), now);
        return true;
    }

    public void flushAsync() {
        if (!dirty.getAndSet(false)) {
            return;
        }
        Map<String, long[]> snapshot = new HashMap<>();
        for (Map.Entry<String, Counter> e : counters.entrySet()) {
            Counter c = e.getValue();
            snapshot.put(e.getKey(), new long[]{c.minted, c.redeemed, c.epoch});
        }
        db.call(() -> {
            db.saveCirculation(snapshot);
            return null;
        }).exceptionally(t -> {
            dirty.set(true);
            return null;
        });
    }
}
