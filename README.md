# VaultBank

VaultBank 是一款 Paper 26.1 以上的經濟插件。除了一般的銀行餘額、轉帳與排行榜，還支援**多幣種**與**幣種兌換**，並加入中世紀風格的**實體貨幣**（硬幣與鈔票）和**不記名支票**：玩家可以把餘額提領成物品拿去交易、放進箱子、賣給商店，再到銀行存回來。每一枚貨幣都有伺服器簽章，玩家無法偽造。

## 功能特性

* **完整的經濟插件**：
  * 透過 Vault 提供經濟服務，商店、拍賣、在線獎勵等使用 Vault 的插件不用改任何設定。
  * 餘額支援小數（預設 2 位）、上限、起始金額；轉帳可設最低金額與手續費。
  * 第一次啟動時自動匯入 TheosisEconomy 的所有帳戶（只讀不改原資料，只匯入一次）。
* **多幣種**：
  * 除了 Vault 綁定的「元」，可以在 `config.yml` 的 `currencies` 加入任意幣種，每個幣種有自己的銀行餘額、小數位數、上限、轉帳與支票規則、利率。
  * 每個幣種各自開關：轉帳、支票、利息、排行榜、實體貨幣。
  * 內建**企鵝幣**（預設停用）：一枚 1 企鵝幣，外觀是壓印企鵝的古銀幣 3D 模型。
  * 可以從 ExcellentEconomy 一次性匯入某個貨幣的所有餘額（SQLite 直接唯讀讀取，MySQL 時透過它的 API）。
  * 其他插件可透過 `VaultBankAPI` 服務使用任何幣種，例如 [AetherMart](https://github.com/clre20/AetherMart) 的 `type: vaultbank`。
* **幣種兌換**（預設停用）：
  * 每組可設定能不能反方向換（`allow-reverse`）；預設的 元 → 企鵝幣 只能單向，企鵝幣不能換回元。
  * **固定匯率**，或**浮動匯率**：全服兌換會推動匯率，沒人換時慢慢回到基準；匯率有上下限，可收手續費。
  * 浮動匯率用恆定乘積計算，拆成很多筆或來回兌換都不會多賺。
  * `/vb exchange` 介面先報價、再確認；確認前匯率變差會重新報價。
* **PlaceholderAPI**：`%vaultbank_balance_<幣種>%`、`%vaultbank_balance_formatted_<幣種>%`、`%vaultbank_rank_<幣種>%`、`%vaultbank_rate_<付出>_<換到>%`、`%vaultbank_currency_<幣種>%`（省略幣種＝元）。
* **實體貨幣**：
  * 硬幣：1 元銅幣、5 元鐵幣、10 元銀幣、50 元金幣；鈔票：100 元綠鈔、500 元藍鈔、1000 元紫鈔。
  * 同面額的每一枚完全相同，可以堆疊，都視為同一個物品。
  * 提取時可以讓**系統自動配**（最大面額優先），也可以**自己選面額與數量**，背包放不下會直接提示。
* **不記名支票**：
  * 從餘額開出任意整數金額的支票，任何人拿到都能到銀行兌現。
  * 每張支票有唯一編號，同一張只能兌現一次，複製出來的支票會被拒絕。
* **金券**（管理員發行）：
  * 在 `/vb admin` 的金券管理建立：自訂名稱與描述（可用 & 顏色碼）、幣種、每張面額、張數、有效期限，**22 款外觀**（A～V）任選。
  * 不扣任何人的錢、不計入流通量，玩家拿到後到銀行存入就兌現；適合活動獎金、大量發放。
  * 一批一個批號，同批的金券可以疊加；每批記錄發出與兌現的張數，兌現超過發出的張數會被拒收並通知管理員。
  * 發出後仍可改名稱、描述、樣式、有效期限，或整批作廢；已發出的金券在玩家拿起來、打開容器或進服時自動更新。
* **管理員選單**：`/vb admin` 一個畫面整合金券管理、流通量統計與重置、發放實體貨幣、管理玩家餘額、查看玩家交易紀錄、重新載入、檢查更新。
* **防偽與防複製**：
  * 貨幣、支票與金券都不能用鐵砧改名。
  * 貨幣與支票帶有伺服器密鑰的簽章，改名、套外觀、手動加標籤都做不出能存入的貨幣。
  * 記錄每種面額的發行量與回收量；回收超過發行（代表有人利用漏洞複製）時，自動通知管理員。
  * 存提時依「不會兩邊都有」的順序存檔，伺服器當機也不會變成錢與物品各留一份。
* **3D 外觀材質包**：
  * Java 版：貨幣、鈔票與支票都是有厚度的 3D 模型，經 [HttpHub](https://github.com/clre20/HttpHub) 以獨立的材質包發送，不會蓋掉其他插件的材質包；沒有 HttpHub 時自己開 HTTP 伺服器（`resource-pack.java.self-host`）。
  * 有安裝 [MCPackHub](https://github.com/clre20/MCPackHub) 時，Java 版與基岩版材質包都交給它和其他插件的材質包合併成一份再發送（`resource-pack.use-mcpackhub`）。
  * 基岩版：自動產生 `.mcpack` 與 Geyser 自訂物品對照檔，放進 Geyser 資料夾。
  * 外觀放在 `plugins/VaultBank/textures/`，檔名用面額 id：**模型** `<id>.json`（例如 Blockbench 匯出）優先，其次**圖片** `<id>.png`（自動加厚度），都沒有就用設定的**原版物品外觀**；改完 `/vb reload`。
* **箱子介面**：
  * `/vb` 打開銀行：存入、提取、開支票、轉帳、兌換、交易紀錄、收款開關，並顯示每個幣種的餘額與排名。
  * 所有幣種共用一個存入介面，丟進去的貨幣與支票各自存到對應的幣種。
  * 介面能做的事都有對應的指令。
  * 基岩版玩家（Geyser／Floodgate）的介面也有貨幣圖示；要輸入金額時跳出基岩版輸入框，不用聊天室。
* **交易紀錄**：
  * 存提、轉帳、支票、管理員操作、其他插件透過 Vault 的存提（會記下是哪個插件）都有紀錄，預設保留 30 天後自動刪除。
* **效能**：
  * 所有餘額放在記憶體，變動只標記，每 5 秒批次寫入 SQLite（預設）或 MySQL（storage.database，換類型時自動搬移舊資料）；資料庫只用一條背景執行緒。MySQL 連線每 30 秒最多確認一次，寫入失敗後下一次存取會立即重新確認並重連。
  * 其他插件可以從任何執行緒呼叫 Vault，不會算錯或卡住主執行緒。
* **所有文字都可自訂**：
  * 聊天訊息、介面、物品名稱與描述、後台訊息全部在 `messages.yml`。
  * `config.yml` 與 `messages.yml` 缺少的項目會在啟動與 `/vb reload` 時自動補上，保留原本的值。
* **版本檢查**：
  * 啟動時在背景向 GitHub Releases 檢查一次，也可以用 `/vb version` 手動檢查；結果快取 10 分鐘，不會定時輪詢。
  * 有新版本時，具有 `vaultbank.version` 權限的管理員登入 3 秒後會收到提醒；兩項功能都能在 `config.yml` 關閉。

## 指令與權限

本插件主指令為 `/vaultbank`（別名 `/vb`）。

| 指令 | 說明 | 執行端 | 權限節點 | 預設 |
| :--- | :--- | :--- | :--- | :--- |
| `/vb` 或 `/vb menu` | 打開銀行選單 | 遊戲內 | `vaultbank.use` | 所有人 |
| `/vb help` | 顯示指令說明 | 遊戲內 / 控制台 | 無 | 所有人 |
| `/vb balance [玩家]`、`/money [玩家]` | 查看自己（或他人）的餘額與排名 | 遊戲內 / 控制台 | `vaultbank.balance`（他人：`vaultbank.balance.others`） | 所有人（他人：OP） |
| `/vb pay <玩家> <金額> [幣種]`、`/pay` | 轉帳（可轉給離線玩家） | 遊戲內 | `vaultbank.pay` | 所有人 |
| `/vb paytoggle` | 開關是否接受別人轉帳 | 遊戲內 | `vaultbank.paytoggle` | 所有人 |
| `/vb baltop [幣種] [頁]`、`/baltop` | 餘額排行榜（玩家只看得到自己的排名，在 `/money` 與 `/vb` 選單） | 遊戲內 / 控制台 | `vaultbank.baltop` | OP |
| `/vb deposit [hand\|all]` | 存入手上或背包裡的貨幣與支票；不加參數開啟存入介面 | 遊戲內 | `vaultbank.deposit` | 所有人 |
| `/vb withdraw [金額] [幣種]` | 系統自動配面額提取；不加參數開啟提取介面（`/vb withdraw <幣種>` 開該幣種） | 遊戲內 | `vaultbank.withdraw` | 所有人 |
| `/vb withdraw <面額> <數量> [幣種]` | 指定面額提取，例如 `/vb withdraw 100 5`、`/vb withdraw 1 20 penguin` | 遊戲內 | `vaultbank.withdraw` | 所有人 |
| `/vb cheque [金額] [幣種]` | 開支票；不加金額時在聊天室輸入 | 遊戲內 | `vaultbank.cheque` | 所有人 |
| `/vb exchange [<付出> <換到> <數量>]` | 兌換幣種；不加參數開啟兌換介面 | 遊戲內 | `vaultbank.exchange` | 所有人 |
| `/vb exchange rates` | 查看目前匯率 | 遊戲內 / 控制台 | `vaultbank.exchange` | 所有人 |
| `/vb log [頁]` | 自己的交易紀錄 | 遊戲內 | `vaultbank.log` | 所有人 |
| `/vb log <玩家> [頁]` | 他人的交易紀錄 | 遊戲內 / 控制台 | `vaultbank.log.others` | OP |
| `/vb admin` | 打開管理員選單（裡面每個功能另外需要各自的權限） | 遊戲內 | `vaultbank.admin.menu` | OP |
| `/vb voucher` | 打開金券管理介面 | 遊戲內 | `vaultbank.admin.voucher` | OP |
| `/vb voucher list` | 列出所有金券批次 | 遊戲內 / 控制台 | `vaultbank.admin.voucher` | OP |
| `/vb voucher create <面額> <張數> [幣種]` | 建立一批金券放進自己背包（名稱、描述、樣式之後在介面改） | 遊戲內 | `vaultbank.admin.voucher` | OP |
| `/vb voucher give <批號> <張數>` | 從某一批再領取 | 遊戲內 | `vaultbank.admin.voucher` | OP |
| `/vb voucher void <批號>` | 整批作廢 | 遊戲內 / 控制台 | `vaultbank.admin.voucher` | OP |
| `/vb eco <give\|take\|set\|reset> <玩家> [金額] [幣種]`、`/eco` | 管理玩家餘額 | 遊戲內 / 控制台 | `vaultbank.admin.eco` | OP |
| `/vb give <玩家> <面額> [數量]` | 直接發放實體貨幣（不扣款，不計入流通量）；其他幣種用面額名稱，例如 `penguin_1` | 遊戲內 / 控制台 | `vaultbank.admin.give` | OP |
| `/vb audit [幣種]` | 各幣種的貨幣流通量、未兌現支票、全服餘額統計 | 遊戲內 / 控制台 | `vaultbank.admin.audit` | OP |
| `/vb audit reset <all\|幣種\|面額>` | 重置流通量（發行與回收歸零）；之前提取的貨幣仍可存入，但不再計入 | 遊戲內 / 控制台 | `vaultbank.admin.audit.reset` | OP |
| `/vb reload` | 重新載入設定、文字與材質包 | 遊戲內 / 控制台 | `vaultbank.reload` | OP |
| `/vb version` | 查看版本並檢查更新，有新版時登入會收到提醒 | 遊戲內 / 控制台 | `vaultbank.version` | OP |

> 有 `vaultbank.admin.alert` 的人會收到偽造貨幣、重複兌現支票、流通量異常的警告。`vaultbank.player` 包含所有玩家權限，`vaultbank.admin` 包含所有管理員權限，`vaultbank.*` 包含全部。

## 安裝與設定

1. 需要 [Vault](https://www.spigotmc.org/resources/vault.34315/)。建議安裝 [MCPackHub](https://github.com/clre20/MCPackHub) 或 [HttpHub](https://github.com/clre20/HttpHub)，沒有時插件自己提供下載；基岩版玩家需要 Geyser。
2. **從 TheosisEconomy 換過來**：關服 → 移除 TheosisEconomy 的 jar（`plugins/TheosisEconomy/` 資料夾留著）→ 放入 VaultBank → 開服。後台會顯示匯入了幾個帳戶與總額。TheosisEconomy 還裝著的話，VaultBank 不會接手經濟並在後台提示。
3. 如果有 EssentialsX，請關閉它的 `/money`、`/eco`、`/baltop`、`/pay`，或在 `commands.yml` 把這些指令指到 VaultBank。
4. 基岩版：第一次啟動後重開一次伺服器，Geyser 才會載入 VaultBank 的材質包與自訂物品（新增幣種或面額後也一樣）。
5. **從 ExcellentEconomy 換過來**：在 `currencies.<幣種>.import.excellent-economy` 填 ExcellentEconomy 的貨幣 id，把該幣種 `enabled` 改成 `true`，`/vb reload`。後台顯示匯入結果後移除 ExcellentEconomy（它在的時候也會搶 `/money`、`/pay`）。每個幣種只匯入一次。

```yaml
# config.yml：啟用企鵝幣並從 ExcellentEconomy 的 penguin 匯入
currencies:
  penguin:
    enabled: true
    import:
      excellent-economy: "penguin"
```

| 設定 | 說明 |
| :--- | :--- |
| `currency.decimal-places` / `default-balance` / `max-balance` | 小數位數、起始金額、餘額上限 |
| `denominations.*` | 「元」的個別面額是否可以提取 |
| `currencies.<幣種>.*` | 其他幣種：開關、小數、上限、功能開關、轉帳／支票／利息規則、ExcellentEconomy 匯入、面額與外觀 |
| `exchange.*` | 兌換開關、手續費、每組兌換的固定或浮動匯率 |
| `storage.save-interval-seconds` | 餘額批次寫入的間隔 |
| `baltop.*` | 排行榜更新間隔、每頁人數、最低上榜金額 |
| `pay.min-amount` / `fee-percent` | 最低轉帳金額、轉帳手續費 |
| `withdraw.max-items` | 一次最多提取幾枚／張 |
| `cheque.min-amount` / `max-amount` / `fee-percent` | 支票金額上下限、手續費 |
| `interest.*` | 利息（預設關閉）：利率、間隔、上限、是否只發給在線玩家 |
| `logs.*` | 交易紀錄開關、保留天數、是否記錄其他插件的存提 |
| `vouchers.*` | 金券：一次最多發幾張、面額上限、預設樣式、結束的批次保留天數 |
| `anti-counterfeit.alert-admins` / `confiscate-invalid` | 是否通知管理員、偽造品是否沒收 |
| `anti-counterfeit.block-quickshop` | 箱子商店（QuickShop-Hikari）不能販售或收購貨幣、支票與兌換券；開店時擋下，已開好的商店在交易時擋下，潛影盒、束口袋裡的也會檢查（1.6.0） |
| `resource-pack.use-mcpackhub` | 有裝 MCPackHub 時是否交給它合併後發送 |
| `resource-pack.java.*` | 材質包開關、是否強制、沒有 HttpHub 時的自訂網址與內建 HTTP 伺服器 |
| `resource-pack.bedrock.*` | 是否自動放進 Geyser、Geyser 資料夾位置 |
| `resource-pack.model.*` | 3D 模型厚度 |
| `gui.chat-input-timeout-seconds` / `action-cooldown-ms` / `bedrock-open-delay-ticks` | 聊天輸入逾時、操作最短間隔、基岩版切換介面的間隔 |
| `migration.import-theosis-economy` | 第一次啟動是否匯入 TheosisEconomy |
| `update-checker.*` | 啟動時檢查更新、登入提醒 |

## 防偽說明

* 密鑰在 `plugins/VaultBank/secret.key`，第一次啟動自動產生，**請勿外流**。刪掉它重開會產生新密鑰，所有已發出的貨幣與支票都會失效。
* 創造模式複製出來的貨幣簽章有效，這只有創造模式的管理員做得到；`/vb audit` 的流通量會顯示異常。
* 流通量只記錄**從銀行提取**的貨幣：提取時發行數 +1，這些貨幣存回來時回收數 +1。`/vb give` 發放的貨幣不記錄，存入時也不算回收，所以管理員發錢不會再被當成複製。
* 數字已經亂掉（例如更新前管理員發過錢）時用 `/vb audit reset` 重置：發行與回收歸零並進入下一輪，之前提取的貨幣照樣能存入，只是不再計入。
* 不同輪次與管理員發放的貨幣外觀相同，但不會疊在一起。
* 金券的簽章只包含批號，面額、幣種、有效期限都以伺服器上的批次資料為準，改物品資料也改不了金額。複製出來的金券最多只能兌現到該批發出的張數，多出來的會退回（不沒收，因為先兌現的可能才是複製品）並通知管理員。
* 金券外觀檔在 `plugins/VaultBank/textures/voucher_a.png`～`voucher_v.png`，可以直接替換。

---

# VaultBank

VaultBank is an economy plugin for Paper 26.1+. Besides bank balances, payments and a leaderboard, it supports **multiple currencies** and **currency exchange**, and adds medieval-style **physical money** (coins and banknotes) and **bearer cheques**: players can withdraw their balance as items to trade, store in chests or sell to shops, then deposit them back at the bank. Every coin carries a server signature, so players can't forge money.

## Features

* **A complete economy plugin**:
  * Provides the Vault economy, so shops, auctions, online rewards and other Vault plugins work without any changes.
  * Decimal balances (2 places by default), a balance cap and a starting balance; payments can have a minimum amount and a fee.
  * Imports every TheosisEconomy account on first start (read-only, once).
* **Multiple currencies**:
  * Besides the Vault-bound "yuan", add any currency under `currencies` in `config.yml`; each has its own bank balance, decimals, cap, payment and cheque rules, and interest.
  * Each currency switches payments, cheques, interest, leaderboard and physical money on or off separately.
  * Ships with **penguin coins** (disabled by default): 1 penguin coin each, an ancient silver coin with an embossed penguin as a 3D model.
  * Balances of one ExcellentEconomy currency can be imported once (read directly from SQLite, or through its API with MySQL).
  * Other plugins can use any currency through the `VaultBankAPI` service, e.g. `type: vaultbank` in [AetherMart](https://github.com/clre20/AetherMart).
* **Currency exchange** (disabled by default):
  * Each pair can allow or forbid the reverse direction (`allow-reverse`); the default yuan → penguin pair is one-way.
  * **Fixed rates**, or **floating rates**: server-wide trading moves the rate, which drifts back to the base when nobody trades; rates have limits and a fee can be charged.
  * Floating rates use a constant product, so splitting a trade or trading back and forth never earns extra.
  * The `/vb exchange` GUI quotes first and then asks for confirmation; if the rate gets worse before you confirm, it quotes again.
* **PlaceholderAPI**: `%vaultbank_balance_<currency>%`, `%vaultbank_balance_formatted_<currency>%`, `%vaultbank_rank_<currency>%`, `%vaultbank_rate_<from>_<to>%`, `%vaultbank_currency_<currency>%` (no currency = yuan).
* **Physical money**:
  * Coins: 1 copper, 5 iron, 10 silver, 50 gold; banknotes: 100 green, 500 blue, 1000 purple.
  * Every coin of the same value is identical, stacks and counts as the same item.
  * Withdraw by letting the **system pick denominations** (largest first) or **choose denominations and amounts yourself**; you're told right away if they don't fit.
* **Bearer cheques**:
  * Write a cheque for any whole amount from your balance; whoever holds it can cash it at the bank.
  * Each cheque has a unique serial and can be cashed only once; copies are rejected.
* **Vouchers** (issued by admins):
  * Created in the voucher manager of `/vb admin`: custom name and description (& colour codes), currency, face value, count, expiry, and **22 designs** (A–V).
  * Nobody is charged and they are not counted as circulation; players cash them by depositing at the bank. Made for event prizes and bulk hand-outs.
  * One batch ID per batch and vouchers of the same batch stack; each batch tracks how many were issued and cashed, and anything beyond the issued count is refused and reported to admins.
  * Name, description, design and expiry can still be changed after issuing, or the whole batch voided; issued vouchers update when a player holds them, opens a container or joins.
* **Admin menu**: `/vb admin` puts vouchers, circulation stats and reset, physical money hand-outs, balance management, player history, reload and the update check in one place.
* **Anti-counterfeit and anti-duplication**:
  * Money, cheques and vouchers cannot be renamed in an anvil.
  * Money and cheques carry a signature made with the server key; renaming, re-skinning or adding tags by hand can't make depositable money.
  * Minted and redeemed counts are tracked per denomination; when more is redeemed than minted (someone duplicated money through a bug), admins are alerted.
  * Deposits and withdrawals save in an order that never leaves both, so a crash can't leave the money and the items at the same time.
* **3D resource pack**:
  * Java: coins, banknotes and cheques are 3D models with thickness, sent through [HttpHub](https://github.com/clre20/HttpHub) as a separate pack that doesn't replace other plugins' packs; without HttpHub the plugin runs its own HTTP server (`resource-pack.java.self-host`).
  * With [MCPackHub](https://github.com/clre20/MCPackHub) installed, the Java and Bedrock packs are merged with other plugins' packs and sent as one (`resource-pack.use-mcpackhub`).
  * Bedrock: a `.mcpack` and Geyser custom item mappings are generated and put into the Geyser folder.
  * Looks live in `plugins/VaultBank/textures/`, named by denomination id: a **model** `<id>.json` (e.g. exported from Blockbench) first, then an **image** `<id>.png` (thickness added automatically), otherwise the configured **vanilla item**; run `/vb reload` after changes.
* **Chest GUI**:
  * `/vb` opens the bank: deposit, withdraw, cheques, payments, exchange, history and the payment toggle, with your balance and rank for every currency.
  * One deposit screen for all currencies; money and cheques dropped in go to their own currency.
  * Everything the GUI does also has a command.
  * Bedrock players (Geyser / Floodgate) see currency icons too, and amounts are entered in a Bedrock input form instead of chat.
* **Transaction history**:
  * Deposits, withdrawals, payments, cheques, admin actions and Vault deposits/withdrawals by other plugins (with the plugin name) are recorded and deleted after 30 days by default.
* **Performance**:
  * All balances are kept in memory; changes are only marked and batch-written every 5 seconds to SQLite (default) or MySQL (storage.database; data is migrated when you switch), on one background thread. The MySQL connection is checked at most every 30 seconds; after a failed write, the next access checks it again and reconnects right away.
  * Other plugins can call Vault from any thread without wrong results or blocking the main thread.
* **All text is customizable**:
  * Chat messages, GUIs, item names and lore, and console messages are all in `messages.yml`.
  * Missing keys in `config.yml` and `messages.yml` are added on start and `/vb reload`, keeping your values.
* **Update checker**:
  * Checks GitHub Releases once in the background on start, or manually with `/vb version`; results are cached for 10 minutes with no polling.
  * Admins with `vaultbank.version` get a notice 3 seconds after joining when a new version is out; both can be turned off in `config.yml`.

## Commands & Permissions

Main command: `/vaultbank` (alias `/vb`).

| Command | Description | Executor | Permission Node | Default |
| :--- | :--- | :--- | :--- | :--- |
| `/vb` or `/vb menu` | Open the bank menu | Player | `vaultbank.use` | Everyone |
| `/vb help` | Show command help | Player / Console | None | Everyone |
| `/vb balance [player]`, `/money [player]` | Your (or someone's) balance and rank | Player / Console | `vaultbank.balance` (others: `vaultbank.balance.others`) | Everyone (others: OP) |
| `/vb pay <player> <amount> [currency]`, `/pay` | Pay someone (offline players too) | Player | `vaultbank.pay` | Everyone |
| `/vb paytoggle` | Turn receiving payments on or off | Player | `vaultbank.paytoggle` | Everyone |
| `/vb baltop [currency] [page]`, `/baltop` | Balance leaderboard (players only see their own rank, in `/money` and the `/vb` menu) | Player / Console | `vaultbank.baltop` | OP |
| `/vb deposit [hand\|all]` | Deposit money and cheques from your hand or inventory; no argument opens the deposit GUI | Player | `vaultbank.deposit` | Everyone |
| `/vb withdraw [amount] [currency]` | Withdraw with denominations picked for you; no argument opens the withdraw GUI (`/vb withdraw <currency>` opens that currency) | Player | `vaultbank.withdraw` | Everyone |
| `/vb withdraw <denomination> <count> [currency]` | Withdraw specific denominations, e.g. `/vb withdraw 100 5`, `/vb withdraw 1 20 penguin` | Player | `vaultbank.withdraw` | Everyone |
| `/vb cheque [amount] [currency]` | Write a cheque; without an amount you type it in chat | Player | `vaultbank.cheque` | Everyone |
| `/vb exchange [<from> <to> <amount>]` | Exchange currencies; no argument opens the exchange GUI | Player | `vaultbank.exchange` | Everyone |
| `/vb exchange rates` | Show current rates | Player / Console | `vaultbank.exchange` | Everyone |
| `/vb log [page]` | Your transaction history | Player | `vaultbank.log` | Everyone |
| `/vb log <player> [page]` | Someone else's history | Player / Console | `vaultbank.log.others` | OP |
| `/vb eco <give\|take\|set\|reset> <player> [amount] [currency]`, `/eco` | Manage player balances | Player / Console | `vaultbank.admin.eco` | OP |
| `/vb give <player> <denomination> [count]` | Hand out physical money directly (not charged, not counted as minted); other currencies use the denomination name, e.g. `penguin_1` | Player / Console | `vaultbank.admin.give` | OP |
| `/vb admin` | Open the admin menu (each feature inside needs its own permission) | Player | `vaultbank.admin.menu` | OP |
| `/vb voucher [list]` | Open the voucher manager, or list all batches | Player / Console | `vaultbank.admin.voucher` | OP |
| `/vb voucher create <value> <count> [currency]` | Create a batch and put it in your inventory | Player | `vaultbank.admin.voucher` | OP |
| `/vb voucher give <batch> <count>` / `void <batch>` | Take more from a batch / void a whole batch | Player (give) / Console (void) | `vaultbank.admin.voucher` | OP |
| `/vb audit [currency]` | Money in circulation, uncashed cheques and total balances per currency | Player / Console | `vaultbank.admin.audit` | OP |
| `/vb audit reset <all\|currency\|denomination>` | Reset circulation (minted and redeemed back to zero); money withdrawn earlier can still be deposited but no longer counts | Player / Console | `vaultbank.admin.audit.reset` | OP |
| `/vb reload` | Reload settings, text and the resource pack | Player / Console | `vaultbank.reload` | OP |
| `/vb version` | Show the version and check for updates; admins are reminded on join when one is out | Player / Console | `vaultbank.version` | OP |

> Players with `vaultbank.admin.alert` are warned about forged money, cheques cashed twice and abnormal circulation. `vaultbank.player` includes every player permission, `vaultbank.admin` every admin permission, and `vaultbank.*` everything.

## Installation & Configuration

1. Requires [Vault](https://www.spigotmc.org/resources/vault.34315/). [MCPackHub](https://github.com/clre20/MCPackHub) or [HttpHub](https://github.com/clre20/HttpHub) is recommended; without them the plugin serves the pack itself. Bedrock players need Geyser.
2. **Switching from TheosisEconomy**: stop the server → remove the TheosisEconomy jar (keep the `plugins/TheosisEconomy/` folder) → add VaultBank → start. The console shows how many accounts and how much was imported. If TheosisEconomy is still installed, VaultBank doesn't take over the economy and says so in the console.
3. With EssentialsX, disable its `/money`, `/eco`, `/baltop` and `/pay`, or point those commands to VaultBank in `commands.yml`.
4. Bedrock: restart once after the first start so Geyser loads VaultBank's pack and custom items (also after adding currencies or denominations).
5. **Switching from ExcellentEconomy**: put the ExcellentEconomy currency id in `currencies.<currency>.import.excellent-economy`, set that currency's `enabled` to `true` and run `/vb reload`. After the console shows the result, remove ExcellentEconomy (while installed it also takes `/money` and `/pay`). Each currency is imported only once.

```yaml
# config.yml: enable penguin coins and import ExcellentEconomy's penguin currency
currencies:
  penguin:
    enabled: true
    import:
      excellent-economy: "penguin"
```

| Option | Description |
| :--- | :--- |
| `currency.decimal-places` / `default-balance` / `max-balance` | Decimals, starting balance, balance cap |
| `denominations.*` | Whether each "yuan" denomination can be withdrawn |
| `currencies.<currency>.*` | Other currencies: on/off, decimals, cap, feature toggles, payment / cheque / interest rules, ExcellentEconomy import, denominations and looks |
| `exchange.*` | Exchange on/off, fee, fixed or floating rate per pair |
| `storage.save-interval-seconds` | Balance batch-write interval |
| `baltop.*` | Leaderboard refresh interval, entries per page, minimum balance to be listed |
| `pay.min-amount` / `fee-percent` | Minimum payment, payment fee |
| `withdraw.max-items` | Max coins / notes per withdrawal |
| `cheque.min-amount` / `max-amount` / `fee-percent` | Cheque limits and fee |
| `interest.*` | Interest (off by default): rate, interval, cap, online players only |
| `logs.*` | History on/off, days to keep, whether to log other plugins' deposits and withdrawals |
| `vouchers.*` | Vouchers: max per issue, face value cap, default design, retention of finished batches |
| `anti-counterfeit.alert-admins` / `confiscate-invalid` | Alert admins, confiscate forged items |
| `anti-counterfeit.block-quickshop` | Chest shops (QuickShop-Hikari) can't sell or buy currency, cheques or vouchers; blocked when the shop is created and, for existing shops, on every trade; items inside shulker boxes and bundles are checked too (1.6.0) |
| `resource-pack.use-mcpackhub` | Hand the packs to MCPackHub when it is installed |
| `resource-pack.java.*` | Pack on/off, required, custom URL and built-in HTTP server when there's no HttpHub |
| `resource-pack.bedrock.*` | Put the pack into Geyser automatically, Geyser folder location |
| `resource-pack.model.*` | 3D model thickness |
| `gui.chat-input-timeout-seconds` / `action-cooldown-ms` / `bedrock-open-delay-ticks` | Chat input timeout, minimum time between actions, delay when switching Bedrock GUIs |
| `migration.import-theosis-economy` | Import TheosisEconomy on first start |
| `update-checker.*` | Check for updates on start, notify on join |

## Anti-counterfeit Notes

* The key is `plugins/VaultBank/secret.key`, generated on first start. **Never share it.** Deleting it and restarting creates a new key and invalidates every coin and cheque already issued.
* Money copied in creative mode has a valid signature; only creative-mode admins can do that, and the circulation in `/vb audit` will look abnormal.
* Circulation only tracks money **withdrawn from the bank**: withdrawing adds to minted, and depositing that money back adds to redeemed. Money from `/vb give` isn't tracked and doesn't count as redeemed when deposited, so admin hand-outs are no longer mistaken for duplication.
* If the numbers are already off (e.g. admins handed out money before an update), reset them with `/vb audit reset`: minted and redeemed go back to zero for a new round; money withdrawn earlier can still be deposited but no longer counts.
* Money from different rounds and from admin hand-outs looks the same but doesn't stack together.
