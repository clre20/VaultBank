package clre20.vaultBank.pack;

import clre20.vaultBank.VaultBank;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 材質包。發送方式依序選第一個可用的：
 * <ol>
 *   <li>MCPackHub：Java 版與基岩版都交給它和其他插件的材質包合併後發送。</li>
 *   <li>HttpHub：Java 版經 HttpHub 以獨立的包發送，不會取代其他插件的材質包。</li>
 *   <li>config 的 resource-pack.java.url：自己架設的網址。</li>
 *   <li>內建 HTTP 伺服器（resource-pack.java.self-host）。</li>
 * </ol>
 * 沒有交給 MCPackHub 時，基岩版的 .mcpack 放進 Geyser 的資料夾（Geyser 重啟後生效）；
 * 自訂物品對照檔一律放進 Geyser 的資料夾。
 */
public final class PackService implements Listener {

    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("VaultBank-java-pack".getBytes(StandardCharsets.UTF_8));

    private final VaultBank plugin;
    private HubBridge hub;
    private SelfHost self;
    private PackHubLink packHub;
    private volatile PackBuilder.Built built;
    private String lastSentSha1;
    /** 每個玩家最後收到的材質包網址（只為了下載失敗時寫進後台，結束狀態或離線時移除）。 */
    private final Map<UUID, String> sentUrls = new ConcurrentHashMap<>();
    private Method floodgateCheck;
    private Object floodgateApi;

    public PackService(VaultBank plugin) {
        this.plugin = plugin;
        initFloodgate();
    }

    /** 重新產生材質包（背景執行），完成後在主執行緒發布。 */
    public void rebuild() {
        connectPackHub();
        boolean viaHub = packHub != null;
        File geyserDir = geyserFolder();
        File dataDir = plugin.getDataFolder();
        plugin.database().call(() -> {
            PackBuilder.Built b = new PackBuilder(plugin).build();
            File out = new File(dataDir, "pack");
            if (!out.isDirectory() && !out.mkdirs()) {
                throw new IOException(clre20.vaultBank.config.ConsoleText.t("folder-failed", "path", out));
            }
            writeIfChanged(new File(out, "VaultBank-java.zip"), b.javaZip());
            writeIfChanged(new File(out, "VaultBank.mcpack"), b.bedrockPack());
            writeIfChanged(new File(out, "VaultBank-geyser-mappings.json"), b.bedrockMappings().getBytes(StandardCharsets.UTF_8));
            boolean bedrockChanged = false;
            if (plugin.config().bedrockPackEnabled() && geyserDir != null) {
                File geyserPack = new File(geyserDir, "packs/VaultBank.mcpack");
                if (viaHub) {
                    // 交給 MCPackHub 合併：拿掉以前放進 Geyser 的包，避免重複載入
                    bedrockChanged |= Files.deleteIfExists(geyserPack.toPath());
                } else {
                    bedrockChanged |= writeIfChanged(geyserPack, b.bedrockPack());
                }
                bedrockChanged |= writeIfChanged(new File(geyserDir, "custom_mappings/VaultBank.json"),
                        b.bedrockMappings().getBytes(StandardCharsets.UTF_8));
            }
            return new Object[]{b, bedrockChanged};
        }).thenAccept(res -> Bukkit.getScheduler().runTask(plugin, () -> {
            PackBuilder.Built b = (PackBuilder.Built) res[0];
            boolean bedrockChanged = (boolean) res[1];
            publish(b);
            if (plugin.config().bedrockPackEnabled()) {
                if (geyserDir == null) {
                    if (Bukkit.getPluginManager().getPlugin("Geyser-Spigot") == null) {
                        plugin.getLogger().info(plugin.messages().console("pack-bedrock-no-geyser"));
                    }
                } else if (bedrockChanged) {
                    plugin.getLogger().warning(plugin.messages().console("pack-bedrock-installed",
                            "folder", geyserDir.getPath()));
                }
            }
        })).exceptionally(t -> {
            plugin.getLogger().warning(plugin.messages().console("pack-build-failed", "reason", String.valueOf(t.getCause() != null ? t.getCause() : t)));
            return null;
        });
    }

    private void publish(PackBuilder.Built b) {
        this.built = b;
        PackHubLink link = packHub;
        if (link != null) {
            link.submit(plugin.config().javaPackEnabled() ? b.javaZip() : null,
                    plugin.config().bedrockPackEnabled() ? b.bedrockPack() : null);
            lastSentSha1 = b.javaSha1();
            return;
        }
        if (!plugin.config().javaPackEnabled()) {
            unregister();
            return;
        }
        Plugin hubPlugin = Bukkit.getPluginManager().getPlugin("HttpHub");
        if (hubPlugin != null && hubPlugin.isEnabled()) {
            closeSelf();
            if (hub == null) {
                hub = new HubBridge(plugin);
            }
            if (!hub.serve(b.javaZip())) {
                hub = null;
            }
        } else {
            hub = null;
        }
        if (hub == null && plugin.config().javaPackUrl().isEmpty()) {
            startSelf();
            if (self == null) {
                plugin.getLogger().warning(plugin.messages().console("pack-java-no-host"));
                return;
            }
            self.publish(b.javaZip());
        } else {
            closeSelf();
        }
        plugin.getLogger().info(plugin.messages().console("pack-java-ready", "sha1", b.javaSha1()));
        if (lastSentSha1 != null && !lastSentSha1.equals(b.javaSha1())) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                send(p);
            }
        }
        lastSentSha1 = b.javaSha1();
    }

    // ---------- 發送方式 ----------

    /** config 允許且 MCPackHub 已啟用時改交給它；否則撤回之前的提交。 */
    private void connectPackHub() {
        if (plugin.config().useMcPackHub() && Bukkit.getPluginManager().isPluginEnabled("MCPackHub")) {
            if (packHub == null) {
                try {
                    packHub = PackHubBridge.create(plugin);
                } catch (LinkageError e) {
                    packHub = null;
                }
                if (packHub != null) {
                    unregister();
                    plugin.getLogger().info(plugin.messages().console("pack-mcpackhub-used"));
                }
            }
            if (packHub != null) {
                packHub.expect();
            }
            return;
        }
        leavePackHub();
    }

    private void leavePackHub() {
        PackHubLink link = packHub;
        packHub = null;
        if (link != null) {
            try {
                link.withdraw();
            } catch (LinkageError | RuntimeException ignored) {
                // MCPackHub 已先停用
            }
        }
    }

    private void startSelf() {
        if (self != null) {
            return;
        }
        String bind = plugin.config().selfHost();
        int port = plugin.config().selfPort();
        try {
            self = new SelfHost(bind, port, plugin.config().selfPublicUrl());
            String url = plugin.config().selfPublicUrl();
            plugin.getLogger().info(plugin.messages().console("pack-self-started", "host", bind, "port", port,
                    "url", url != null ? url : plugin.messages().console("pack-url-auto")));
        } catch (IOException | RuntimeException e) {
            self = null;
            plugin.getLogger().severe(plugin.messages().console("pack-self-failed", "port", port,
                    "reason", String.valueOf(e.getMessage())));
        }
    }

    private void closeSelf() {
        if (self != null) {
            self.close();
            self = null;
        }
    }

    /** 移除自己提供的下載（HttpHub 路徑與內建伺服器）。 */
    public void unregister() {
        if (hub != null) {
            hub.unregister();
            hub = null;
        }
        closeSelf();
    }

    /** 插件停用時：關閉下載，不撤回 MCPackHub 的提交（MCPackHub 會自己移除停用插件的包）。 */
    public void shutdown() {
        packHub = null;
        unregister();
        sentUrls.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(PluginEnableEvent event) {
        String name = event.getPlugin().getName();
        if ((name.equals("MCPackHub") || name.equals("HttpHub")) && built != null) {
            Bukkit.getScheduler().runTask(plugin, this::rebuild);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(PluginDisableEvent event) {
        if (event.getPlugin().getName().equals("MCPackHub") && packHub != null) {
            packHub = null;
            plugin.getLogger().info(plugin.messages().console("pack-mcpackhub-lost"));
            if (built != null) {
                Bukkit.getScheduler().runTask(plugin, this::rebuild);
            }
        } else if (event.getPlugin().getName().equals("HttpHub") && hub != null) {
            hub = null; // HttpHub 停用時會自動移除路徑
            if (built != null) {
                Bukkit.getScheduler().runTask(plugin, this::rebuild);
            }
        }
    }

    // ---------- 發送 ----------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (packHub != null || !plugin.config().javaPackEnabled() || built == null) {
            return;
        }
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                send(p);
            }
        }, plugin.config().javaPackDelayTicks());
    }

    private void send(Player player) {
        PackBuilder.Built b = built;
        if (b == null || packHub != null || isBedrock(player.getUniqueId())) {
            return;
        }
        String url = hub != null ? hub.url(player) : null;
        if (url == null && self != null) {
            url = self.url(player);
            if (url != null) {
                url += "?v=" + b.javaSha1();
            }
        }
        if (url == null) {
            url = plugin.config().javaPackUrl();
        }
        if (url == null || url.isEmpty()) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning(plugin.messages().console("pack-bad-url", "url", url));
            return;
        }
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, uri, b.javaSha1());
        ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .replace(false)
                .required(plugin.config().javaPackRequired())
                .prompt(plugin.messages().component("pack.prompt"))
                .build();
        sentUrls.put(player.getUniqueId(), url);
        player.sendResourcePacks(request);
    }

    /** 只處理 VaultBank 自己的材質包；下載或載入失敗時在後台寫出網址，方便找出原因。交給 MCPackHub 時由它處理。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) {
            return;
        }
        PlayerResourcePackStatusEvent.Status status = event.getStatus();
        if (status == PlayerResourcePackStatusEvent.Status.ACCEPTED
                || status == PlayerResourcePackStatusEvent.Status.DOWNLOADED) {
            return;
        }
        Player player = event.getPlayer();
        String url = sentUrls.remove(player.getUniqueId());
        switch (status) {
            case SUCCESSFULLY_LOADED -> {
            }
            case DECLINED -> plugin.getLogger().info(plugin.messages().console("pack-declined",
                    "player", player.getName()));
            case DISCARDED -> {
            }
            default -> {
                plugin.getLogger().warning(plugin.messages().console("pack-failed",
                        "player", player.getName(), "status", status.name(), "url", url == null ? "?" : url));
                plugin.messages().send(player, "pack.failed");
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sentUrls.remove(event.getPlayer().getUniqueId());
    }

    // ---------- Geyser ----------

    private File geyserFolder() {
        String custom = plugin.config().geyserFolder();
        if (!custom.isEmpty()) {
            File f = new File(custom);
            return f.isDirectory() ? f : null;
        }
        Plugin geyser = Bukkit.getPluginManager().getPlugin("Geyser-Spigot");
        return geyser != null ? geyser.getDataFolder() : null;
    }

    private void initFloodgate() {
        try {
            Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            floodgateApi = api.getMethod("getInstance").invoke(null);
            floodgateCheck = api.getMethod("isFloodgatePlayer", UUID.class);
        } catch (Throwable ignored) {
            floodgateApi = null;
            floodgateCheck = null;
        }
    }

    /** 基岩版玩家（經 Floodgate）不發 Java 材質包。 */
    public boolean isBedrock(UUID id) {
        if (floodgateCheck == null) {
            return false;
        }
        try {
            return (boolean) floodgateCheck.invoke(floodgateApi, id);
        } catch (Throwable e) {
            return false;
        }
    }

    /** 內容不同才寫（寫到暫存檔再替換），回傳是否有寫。 */
    private static boolean writeIfChanged(File file, byte[] data) throws IOException {
        if (file.isFile() && file.length() == data.length && Arrays.equals(Files.readAllBytes(file.toPath()), data)) {
            return false;
        }
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException(clre20.vaultBank.config.ConsoleText.t("folder-failed", "path", parent));
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        Files.write(tmp.toPath(), data);
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return true;
    }
}
