package clre20.vaultBank.hook;

import clre20.vaultBank.VaultBank;
import net.kyori.adventure.text.Component;
import org.bukkit.block.ShulkerBox;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * 箱子商店（QuickShop-Hikari）不能交易本插件的貨幣、支票與兌換券。
 * 開店時（ShopCreateEvent）與每次交易時（ShopPurchaseEvent，買賣兩個方向都會觸發）檢查商店的物品，
 * 所以已經開好的商店也賣不出去。用反射接事件，不需要 QuickShop 的 API 也能編譯；沒裝 QuickShop 時不作用。
 */
public final class QuickShopHook implements Listener {

    private static final String CREATE = "com.ghostchu.quickshop.api.event.management.ShopCreateEvent";
    private static final String PURCHASE = "com.ghostchu.quickshop.api.event.economy.ShopPurchaseEvent";
    private static final String SHOP = "com.ghostchu.quickshop.api.shop.Shop";
    /** 容器內容物最多往裡檢查幾層；再深還有東西就直接擋（避免束口袋一層包一層）。 */
    private static final int MAX_DEPTH = 8;
    /** 一次最多檢查幾件物品；超過就直接擋，避免巢狀容器拖慢伺服器。 */
    private static final int MAX_ITEMS = 1024;

    private final VaultBank plugin;

    private QuickShopHook(VaultBank plugin) {
        this.plugin = plugin;
    }

    /** 有裝 QuickShop 時接上事件；失敗只在後台警告，不影響其他功能。 */
    public static void register(VaultBank plugin) {
        var pm = plugin.getServer().getPluginManager();
        if (!pm.isPluginEnabled("QuickShop-Hikari")) {
            return;
        }
        try {
            ClassLoader loader = pm.getPlugin("QuickShop-Hikari").getClass().getClassLoader();
            QuickShopHook hook = new QuickShopHook(plugin);
            Method getItem = Class.forName(SHOP, true, loader).getMethod("getItem");
            listen(plugin, hook, Class.forName(CREATE, true, loader).asSubclass(Event.class), "shop", getItem);
            listen(plugin, hook, Class.forName(PURCHASE, true, loader).asSubclass(Event.class), "getShop", getItem);
            plugin.getLogger().info(plugin.messages().console("quickshop-hooked"));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.getLogger().warning(plugin.messages().console("quickshop-hook-failed", "reason", e));
        }
    }

    /** getItem 取自 QuickShop 的公開介面 Shop（不依賴內部實作類別）。 */
    private static void listen(VaultBank plugin, QuickShopHook hook, Class<? extends Event> type, String shopGetter, Method getItem)
            throws ReflectiveOperationException {
        Method getShop = type.getMethod(shopGetter);
        // QuickShop 所有事件共用同一個 HandlerList，這裡只處理指定的事件類型
        plugin.getServer().getPluginManager().registerEvent(type, hook, EventPriority.HIGHEST, (listener, event) -> {
            if (type.isInstance(event)) {
                hook.check(event, getShop, getItem);
            }
        }, plugin, true);
    }

    private void check(Event event, Method getShop, Method getItem) {
        if (!plugin.config().blockQuickShop() || !(event instanceof Cancellable c)) {
            return;
        }
        ItemStack item;
        try {
            Object shop = getShop.invoke(event);
            if (shop instanceof Optional<?> o) {
                shop = o.orElse(null);
            }
            if (shop == null) {
                return;
            }
            item = getItem.getDeclaringClass().isInstance(shop) ? (ItemStack) getItem.invoke(shop) : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return;
        }
        if (!contains(item, 0, new int[]{MAX_ITEMS})) {
            return;
        }
        Component reason = plugin.messages().component("quickshop.blocked");
        try {
            // QuickShop 的 setCancelled(boolean, Component) 會把原因顯示給玩家；
            // 分階段的事件只有可取消的階段能取消，其他階段會丟例外，直接略過即可
            event.getClass().getMethod("setCancelled", boolean.class, Component.class).invoke(event, true, reason);
        } catch (ReflectiveOperationException | RuntimeException e) {
            try {
                c.setCancelled(true);
            } catch (RuntimeException ignored) {
                // 這個階段不能取消
            }
        }
    }

    /** 物品本身，或潛影盒、束口袋裡（含多層）有本插件的貨幣、支票、兌換券。 */
    private boolean contains(ItemStack item, int depth, int[] budget) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        if (--budget[0] < 0) {
            return true;
        }
        if (plugin.items().isOurs(item)) {
            return true;
        }
        ItemMeta meta = item.getItemMeta();
        boolean bundle = meta instanceof BundleMeta bm && bm.hasItems();
        ShulkerBox box = meta instanceof BlockStateMeta bsm && bsm.hasBlockState() && bsm.getBlockState() instanceof ShulkerBox s ? s : null;
        if (depth >= MAX_DEPTH) {
            return bundle || (box != null && !box.getInventory().isEmpty());
        }
        if (bundle) {
            for (ItemStack inner : ((BundleMeta) meta).getItems()) {
                if (contains(inner, depth + 1, budget)) {
                    return true;
                }
            }
        }
        if (box != null) {
            for (ItemStack inner : box.getInventory().getContents()) {
                if (contains(inner, depth + 1, budget)) {
                    return true;
                }
            }
        }
        return false;
    }
}
