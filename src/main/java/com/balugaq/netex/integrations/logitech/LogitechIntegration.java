package com.balugaq.netex.integrations.logitech;

/**
 * 仅在 SupportedPluginManager 检测到 LogiTech 插件启动后构造；
 * 构造即代表逻辑链接网格的玩家操作可以放行。方块本体注册已移入正常加载流程（ExpansionItems）。
 */
public class LogitechIntegration {

    public LogitechIntegration() {
        LinkerGrid.markInitialized();
    }
}
