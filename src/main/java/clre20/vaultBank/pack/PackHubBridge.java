package clre20.vaultBank.pack;

import clre20.mCPackHub.api.PackHubService;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** MCPackHub 的實作。只有在 MCPackHub 啟用時才會載入這個類別。 */
final class PackHubBridge implements PackHubLink {

    private final Plugin plugin;
    private final PackHubService hub;

    private PackHubBridge(Plugin plugin, PackHubService hub) {
        this.plugin = plugin;
        this.hub = hub;
    }

    /** MCPackHub 沒有提供服務時回傳 null。 */
    static PackHubLink create(Plugin plugin) {
        PackHubService hub = PackHubService.get();
        return hub == null ? null : new PackHubBridge(plugin, hub);
    }

    @Override
    public void expect() {
        hub.expect(plugin);
    }

    @Override
    public void submit(byte[] java, byte[] bedrock) {
        hub.submit(plugin, java, bedrock);
    }

    @Override
    public void withdraw() {
        hub.withdraw(plugin);
    }

    @Override
    public UUID packId() {
        return hub.javaPackId();
    }
}
