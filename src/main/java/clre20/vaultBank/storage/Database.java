package clre20.vaultBank.storage;

import org.bukkit.plugin.java.JavaPlugin;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite（Paper 內建驅動）。所有資料庫操作都在同一條 I/O 執行緒上執行，連線只在那條執行緒使用。
 */
public final class Database {

    public record AccountRow(String uuid, String name, String balance, boolean accepting) {
    }

    public record LogRow(long time, String type, String uuid, String other, String otherName,
                         String amount, String balance, String detail, String currency) {
    }

    public record ChequeRow(String serial, long amount, String issuer, String issuerName, long issued, String currency) {
    }

    /** 主貨幣以外的餘額。 */
    public record BalanceRow(String uuid, String currency, String balance) {
    }

    public record Redemption(String serial, long time, String redeemer) {
    }

    /** 金券批次。description 用換行分隔。 */
    public record VoucherRow(String id, String currency, long amount, long created, String creator, String creatorName,
                             String name, String description, String style, long issued, long redeemed, long expires,
                             long voided, long updated, int rev) {
    }

    /** 搬移順序。 */
    static final List<String> TABLES = List.of("accounts", "balances", "logs", "cheques", "circulation", "meta", "vouchers");

    private final JavaPlugin plugin;
    private final SqlStore.Settings settings;
    private final Logger logger;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "VaultBank-IO");
        t.setDaemon(true);
        return t;
    });
    /** 只在 I/O 執行緒使用；每個工作開始前由 call() 確認連線（MySQL 斷線時自動重連）。 */
    private SqlStore sql;
    private Connection connection;

    public Database(JavaPlugin plugin, SqlStore.Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.logger = plugin.getLogger();
    }

    /** 開啟並建立資料表（等到完成才回傳）。 */
    public void open() throws Exception {
        call(() -> {
            // 換資料庫類型時會先升級舊資料庫，再把資料搬過來（搬移可能較久，所以等待時間放寬）
            sql = SqlStore.openAndMigrate(plugin, settings, TABLES, Database::schema);
            connection = sql.connection();
            sql.sqlite("PRAGMA journal_mode=WAL");
            sql.sqlite("PRAGMA synchronous=NORMAL");
            return null;
        }).get(10, TimeUnit.MINUTES);
    }

    /** 建立與升級資料表（可重複執行）。MySQL 的 TEXT 不能有預設值，有預設值的欄位用 {key}。 */
    private static void schema(SqlStore db) throws SQLException {
        db.execute("CREATE TABLE IF NOT EXISTS accounts (uuid {key} PRIMARY KEY, name {key} NOT NULL, "
                + "balance {key} NOT NULL, accepting {int} NOT NULL DEFAULT 1)");
        db.execute("CREATE TABLE IF NOT EXISTS logs (id {id}, `time` {int} NOT NULL, "
                + "type {key} NOT NULL, uuid {key} NOT NULL, other {key}, other_name {key}, amount {key} NOT NULL, "
                + "balance {key}, detail {text})");
        db.createIndex("logs_uuid_time", "logs", "uuid, `time`", false);
        db.createIndex("logs_time", "logs", "`time`", false);
        db.execute("CREATE TABLE IF NOT EXISTS cheques (serial {key} PRIMARY KEY, amount {int} NOT NULL, "
                + "issuer {key} NOT NULL, issuer_name {key}, issued {int} NOT NULL, redeemed {int}, redeemer {key})");
        db.execute("CREATE TABLE IF NOT EXISTS circulation (denom {key} PRIMARY KEY, minted {int} NOT NULL, "
                + "redeemed {int} NOT NULL)");
        db.execute("CREATE TABLE IF NOT EXISTS meta (`key` {key} PRIMARY KEY, `value` {text})");
        db.execute("CREATE TABLE IF NOT EXISTS balances (uuid {key} NOT NULL, currency {key} NOT NULL, "
                + "balance {key} NOT NULL, PRIMARY KEY (uuid, currency))");
        db.createIndex("balances_currency", "balances", "currency", false);
        // 1.1.0 起：紀錄與支票多了幣種欄位（舊資料都是主貨幣）
        db.addColumn("logs", "currency", "{key} NOT NULL DEFAULT 'yuan'");
        db.addColumn("cheques", "currency", "{key} NOT NULL DEFAULT 'yuan'");
        // 1.2.0 起：流通量有輪次（重置後進入下一輪；舊資料是第 0 輪）
        db.addColumn("circulation", "epoch", "{int} NOT NULL DEFAULT 0");
        // 1.5.0 起：金券批次
        db.execute("CREATE TABLE IF NOT EXISTS vouchers (id {key} PRIMARY KEY, currency {key} NOT NULL, "
                + "amount {int} NOT NULL, created {int} NOT NULL, creator {key}, creator_name {key}, name {text}, "
                + "description {text}, style {key}, issued {int} NOT NULL, redeemed {int} NOT NULL, "
                + "expires {int} NOT NULL, voided {int} NOT NULL, updated {int} NOT NULL, rev {int} NOT NULL)");
    }

    /** 送出所有排隊中的工作並關閉連線，最多等 30 秒。 */
    public void close() {
        try {
            io.submit(() -> {
                if (sql != null) {
                    sql.close();
                }
            });
            io.shutdown();
            if (!io.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.warning(clre20.vaultBank.config.ConsoleText.t("db-close-timeout"));
                io.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public interface SqlTask<T> {
        T run() throws Exception;
    }

    /** 在 I/O 執行緒上執行。 */
    public <T> CompletableFuture<T> call(SqlTask<T> task) {
        CompletableFuture<T> f = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try {
                    if (sql != null) {
                        connection = sql.connection();
                    }
                    f.complete(task.run());
                } catch (Throwable t) {
                    logger.log(Level.WARNING, clre20.vaultBank.config.ConsoleText.t("db-failed"), t);
                    if (sql != null) {
                        sql.markSuspect();
                    }
                    f.completeExceptionally(t);
                }
            });
        } catch (Exception rejected) {
            f.completeExceptionally(rejected);
        }
        return f;
    }

    // ---------- 帳戶 ----------

    public List<AccountRow> loadAccounts() throws SQLException {
        List<AccountRow> out = new ArrayList<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT uuid, name, balance, accepting FROM accounts")) {
            while (rs.next()) {
                out.add(new AccountRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4) != 0));
            }
        }
        return out;
    }

    public List<BalanceRow> loadBalances() throws SQLException {
        List<BalanceRow> out = new ArrayList<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT uuid, currency, balance FROM balances")) {
            while (rs.next()) {
                out.add(new BalanceRow(rs.getString(1), rs.getString(2), rs.getString(3)));
            }
        }
        return out;
    }

    public void saveAccounts(List<AccountRow> rows) throws SQLException {
        saveAccounts(rows, List.of());
    }

    /** 帳戶與其他幣種餘額在同一個交易裡寫入。 */
    public void saveAccounts(List<AccountRow> rows, List<BalanceRow> balances) throws SQLException {
        if (rows.isEmpty() && balances.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement ps = connection.prepareStatement(sql.upsert("accounts",
                List.of("uuid", "name", "balance", "accepting"), List.of("uuid"), List.of("name", "balance", "accepting")))) {
            for (AccountRow r : rows) {
                ps.setString(1, r.uuid());
                ps.setString(2, r.name());
                ps.setString(3, r.balance());
                ps.setInt(4, r.accepting() ? 1 : 0);
                ps.addBatch();
            }
            ps.executeBatch();
            if (!balances.isEmpty()) {
                try (PreparedStatement pb = connection.prepareStatement(sql.upsert("balances",
                        List.of("uuid", "currency", "balance"), List.of("uuid", "currency"), List.of("balance")))) {
                    for (BalanceRow b : balances) {
                        pb.setString(1, b.uuid());
                        pb.setString(2, b.currency());
                        pb.setString(3, b.balance());
                        pb.addBatch();
                    }
                    pb.executeBatch();
                }
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    // ---------- 交易紀錄 ----------

    public void insertLogs(List<LogRow> rows) throws SQLException {
        if (rows.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO logs (`time`, type, uuid, other, other_name, amount, balance, detail, currency) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (LogRow r : rows) {
                ps.setLong(1, r.time());
                ps.setString(2, r.type());
                ps.setString(3, r.uuid());
                ps.setString(4, r.other());
                ps.setString(5, r.otherName());
                ps.setString(6, r.amount());
                ps.setString(7, r.balance());
                ps.setString(8, r.detail());
                ps.setString(9, r.currency());
                ps.addBatch();
            }
            ps.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    public List<LogRow> queryLogs(String uuid, long since, int offset, int limit) throws SQLException {
        List<LogRow> out = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT `time`, type, uuid, other, other_name, amount, balance, detail, currency FROM logs "
                        + "WHERE uuid = ? AND `time` >= ? ORDER BY `time` DESC, id DESC LIMIT ? OFFSET ?")) {
            ps.setString(1, uuid);
            ps.setLong(2, since);
            ps.setInt(3, limit);
            ps.setInt(4, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new LogRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9)));
                }
            }
        }
        return out;
    }

    public int countLogs(String uuid, long since) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM logs WHERE uuid = ? AND `time` >= ?")) {
            ps.setString(1, uuid);
            ps.setLong(2, since);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** 刪除過期紀錄與過期且已兌現的支票，回傳刪除的紀錄筆數。 */
    public int cleanup(long cutoff) throws SQLException {
        int removed;
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM logs WHERE `time` < ?")) {
            ps.setLong(1, cutoff);
            removed = ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM cheques WHERE redeemed IS NOT NULL AND redeemed < ?")) {
            ps.setLong(1, cutoff);
            ps.executeUpdate();
        }
        return removed;
    }

    // ---------- 支票 ----------

    public void insertCheques(List<ChequeRow> rows) throws SQLException {
        if (rows.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement ps = connection.prepareStatement(sql.insertIgnore("cheques",
                List.of("serial", "amount", "issuer", "issuer_name", "issued", "currency")))) {
            for (ChequeRow r : rows) {
                ps.setString(1, r.serial());
                ps.setLong(2, r.amount());
                ps.setString(3, r.issuer());
                ps.setString(4, r.issuerName());
                ps.setLong(5, r.issued());
                ps.setString(6, r.currency());
                ps.addBatch();
            }
            ps.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    public void markRedeemed(List<Redemption> rows) throws SQLException {
        if (rows.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE cheques SET redeemed = ?, redeemer = ? WHERE serial = ? AND redeemed IS NULL")) {
            for (Redemption r : rows) {
                ps.setLong(1, r.time());
                ps.setString(2, r.redeemer());
                ps.setString(3, r.serial());
                ps.addBatch();
            }
            ps.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    /** 尚未兌現的支票：序號 → 金額。 */
    public Map<String, Long> loadOutstandingCheques() throws SQLException {
        Map<String, Long> out = new HashMap<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT serial, amount FROM cheques WHERE redeemed IS NULL")) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getLong(2));
            }
        }
        return out;
    }

    public Map<String, long[]> chequeStatsByCurrency() throws SQLException {
        Map<String, long[]> out = new HashMap<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT currency, COUNT(*), COALESCE(SUM(amount), 0) FROM cheques "
                     + "WHERE redeemed IS NULL GROUP BY currency")) {
            while (rs.next()) {
                out.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3)});
            }
        }
        return out;
    }

    public long[] chequeStats() throws SQLException {
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*), COALESCE(SUM(amount), 0) FROM cheques WHERE redeemed IS NULL")) {
            return rs.next() ? new long[]{rs.getLong(1), rs.getLong(2)} : new long[]{0, 0};
        }
    }

    // ---------- 流通量 ----------

    public Map<String, long[]> loadCirculation() throws SQLException {
        Map<String, long[]> out = new HashMap<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT denom, minted, redeemed, epoch FROM circulation")) {
            while (rs.next()) {
                out.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3), rs.getLong(4)});
            }
        }
        return out;
    }

    public void saveCirculation(Map<String, long[]> values) throws SQLException {
        if (values.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement(sql.upsert("circulation",
                List.of("denom", "minted", "redeemed", "epoch"), List.of("denom"), List.of("minted", "redeemed", "epoch")))) {
            for (Map.Entry<String, long[]> e : values.entrySet()) {
                ps.setString(1, e.getKey());
                ps.setLong(2, e.getValue()[0]);
                ps.setLong(3, e.getValue()[1]);
                ps.setLong(4, e.getValue()[2]);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    // ---------- 金券 ----------

    public List<clre20.vaultBank.currency.VoucherBatch> loadVouchers() throws SQLException {
        List<clre20.vaultBank.currency.VoucherBatch> out = new ArrayList<>();
        try (Statement s = connection.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, currency, amount, created, creator, creator_name, name, description, "
                     + "style, issued, redeemed, expires, voided, updated, rev FROM vouchers")) {
            while (rs.next()) {
                VoucherRow r = new VoucherRow(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getLong(10), rs.getLong(11), rs.getLong(12), rs.getLong(13), rs.getLong(14), rs.getInt(15));
                if (r.id() != null && clre20.vaultBank.currency.Vouchers.validId(r.id()) && r.currency() != null
                        && r.amount() > 0) {
                    out.add(clre20.vaultBank.currency.Vouchers.fromRow(r));
                }
            }
        }
        return out;
    }

    /** 寫入變動的批次並刪除過期的批次（同一個交易）。 */
    public void saveVouchers(List<VoucherRow> rows, List<String> delete) throws SQLException {
        if (rows.isEmpty() && delete.isEmpty()) {
            return;
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            if (!rows.isEmpty()) {
                try (PreparedStatement ps = connection.prepareStatement(sql.upsert("vouchers",
                        List.of("id", "currency", "amount", "created", "creator", "creator_name", "name", "description",
                                "style", "issued", "redeemed", "expires", "voided", "updated", "rev"),
                        List.of("id"), List.of("name", "description", "style", "issued", "redeemed", "expires",
                                "voided", "updated", "rev")))) {
                    for (VoucherRow r : rows) {
                        ps.setString(1, r.id());
                        ps.setString(2, r.currency());
                        ps.setLong(3, r.amount());
                        ps.setLong(4, r.created());
                        ps.setString(5, r.creator());
                        ps.setString(6, r.creatorName());
                        ps.setString(7, r.name());
                        ps.setString(8, r.description());
                        ps.setString(9, r.style());
                        ps.setLong(10, r.issued());
                        ps.setLong(11, r.redeemed());
                        ps.setLong(12, r.expires());
                        ps.setLong(13, r.voided());
                        ps.setLong(14, r.updated());
                        ps.setInt(15, r.rev());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
            if (!delete.isEmpty()) {
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM vouchers WHERE id = ?")) {
                    for (String id : delete) {
                        ps.setString(1, id);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(auto);
        }
    }

    // ---------- meta ----------

    public String meta(String key) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT `value` FROM meta WHERE `key` = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public void setMeta(String key, String value) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(sql.upsert("meta",
                List.of("key", "value"), List.of("key"), List.of("value")))) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    /** 方便在 I/O 執行緒上做事但不需要回傳值。 */
    public void run(Consumer<Database> task) {
        call(() -> {
            task.accept(this);
            return null;
        });
    }
}
