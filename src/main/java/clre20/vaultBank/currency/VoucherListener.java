package clre20.vaultBank.currency;

import clre20.vaultBank.VaultBank;
import org.bukkit.Bukkit;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.UUID;

/**
 * 1. 貨幣、鈔票、支票、金券都不能用鐵砧改名（也不能拿去鐵砧合併）。
 * 2. 管理員改了金券的名稱、描述、樣式、到期日或作廢後，已發出去的金券在這些時候重畫：
 *    玩家進服、換手上的格子、撿起來、打開任何容器（容器裡和自己背包的都會更新）。
 * 每個事件都先用材質快速過濾，一般物品不花時間；不會主動掃描全服的箱子。
 */
public final class VoucherListener implements Listener {

    private final VaultBank plugin;

    public VoucherListener(VaultBank plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent event) {
        AnvilInventory inv = event.getInventory();
        CurrencyItems ci = plugin.items();
        if (ci.isOurs(inv.getFirstItem()) || ci.isOurs(inv.getSecondItem())) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // 等玩家資料完全載入後再更新
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                refresh(p.getInventory());
            }
        }, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        PlayerInventory inv = event.getPlayer().getInventory();
        int slot = event.getNewSlot();
        ItemStack updated = plugin.items().refreshVoucher(inv.getItem(slot));
        if (updated != null) {
            inv.setItem(slot, updated);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Item entity = event.getItem();
        ItemStack updated = plugin.items().refreshVoucher(entity.getItemStack());
        if (updated != null) {
            entity.setItemStack(updated);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        Inventory top = event.getInventory();
        if (top.getHolder(false) instanceof clre20.vaultBank.gui.Menu) {
            return;
        }
        refresh(top);
        refresh(event.getPlayer().getInventory());
    }

    /** 只看材質相符的格子；最多 54＋41 格，成本很低。 */
    private void refresh(Inventory inv) {
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack s = contents[i];
            if (s == null || s.getType() != CurrencyItems.BASE) {
                continue;
            }
            ItemStack updated = plugin.items().refreshVoucher(s);
            if (updated != null) {
                inv.setItem(i, updated);
            }
        }
    }
}
