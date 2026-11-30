package clre20.vaultBank.pack;

import java.util.UUID;

/** 交給 MCPackHub 合併發送。用介面隔開，沒裝 MCPackHub 時不會載入它的類別。 */
interface PackHubLink {

    /** 開機時告訴 MCPackHub 要等這個插件的材質包。 */
    void expect();

    /** 提交 Java 版 zip 與基岩版 .mcpack（沒有的給 null）。 */
    void submit(byte[] java, byte[] bedrock);

    /** 移除提交的材質包。 */
    void withdraw();

    /** 合併包在玩家端的材質包 ID。 */
    UUID packId();
}
