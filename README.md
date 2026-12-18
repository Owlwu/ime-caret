# IME Caret Color

在 JetBrains 编辑器里用光标颜色显示 Rime 的中英文模式和 Caps Lock 状态。当前预览版为 **1.2.0-preview.3**，本次适配 Windows 上的 IntelliJ IDEA、WebStorm 和 DataGrip 2026.3。

Windows 小狼毫用户只需安装插件 ZIP。macOS 鼠须管用户还需要配置 Lua 上报。两个平台使用同一个 ZIP。

| 状态 | 颜色 |
| --- | --- |
| Rime 中文 | 红色 |
| Rime 英文 | 绿色 |
| Caps Lock | 黄色，优先显示 |
| 未读到受支持的输入法状态 | 编辑器原有颜色 |

插件保留 IdeaVim 或编辑器决定的光标形状和粗细，只在内存中修改光标外观。

## 兼容性与验证范围

在 **Help → About** 中查看 Build 编号。preview.3 适用于 `263.*`，2026.2（`262.*`）用户请继续使用 preview.2。详见 [JetBrains 构建号规则](https://plugins.jetbrains.com/docs/intellij/build-number-ranges.html)。

| Windows x64 版本 | 构建号 | JetBrains Plugin Verifier |
| --- | --- | --- |
| IntelliJ IDEA 2026.3.2 | `IU-263.9005.84` | 兼容 |
| WebStorm 2026.3.2 | `WS-263.9005.87` | 兼容 |
| DataGrip 2026.3.2 | `DB-263.9005.88` | 兼容 |

同一份 ZIP 已使用上述 Windows 发行包的平台库和内置 JNA 插件完成静态兼容性检查。Windows 实机输入法联动待验证。本次验证范围限于表中的三个版本。

## 输入法要求

- Windows 使用小狼毫，试用版以小狼毫 0.17.0 的 Windows TSF 实现为基准。
- macOS 使用鼠须管。Lua 上报需要 librime-lua，自动安装脚本需要 Python 3.9 或以上。脚本默认配置雾凇拼音（方案 ID 为 rime_ice）。使用其他方案时传入实际的方案 ID。

## 安装

拿到 `ime-caret-1.2.0-preview.3.zip` 后，在 **Settings → Plugins → 齿轮菜单 → Install Plugin from Disk** 中直接选择该 ZIP，重启 IDE。使用源码时请先按[构建](#构建)生成插件包。GitHub 的 **Download ZIP** 下载的是源码。

### Windows

确认 IDE 内置的 **Java Native Access (JNA)** 插件已启用。安装本插件后，在代码编辑器或 DataGrip 的 SQL 控制台中选中小狼毫并切换中英文。无需安装 Python、Lua 或单独的 JDK，也无需修改 Rime 配置或重新部署。

1. 在中英文之间切换，观察光标是否在红色和绿色之间变化。
2. 开启 Caps Lock，松开按键后光标应保持黄色。关闭后应恢复当前输入模式的颜色。
3. 用 Alt+Tab 切出再切回 IDE，检查首次输入前的颜色。关闭 Caps Lock 并切换到其他输入法，光标应恢复原色。

如果装过 1.1.x 的小狼毫上报脚本，可以运行 `.\rime\uninstall-rime.ps1` 清理旧配置（使用与安装相同的参数），再从小狼毫托盘菜单选择 **重新部署**。

### macOS

文件默认位于 `~/Library/Rime`。在与插件版本对应的源码根目录中执行安装命令。

```sh
python3 rime/configure.py install
```

其他方案可指定方案 ID，例如 `python3 rime/configure.py install --schema luna_pinyin`。安装后从鼠须管输入法菜单选择 **重新部署**，再回到编辑器切换中英文。卸载上报时执行 `python3 rime/configure.py uninstall`，带上与安装时相同的参数，随后重新部署。

自动安装只修改目标方案的补丁条目，保留首次改动前的 `.ime-caret.bak`，重复安装和卸载都会保留之后对其他条目的修改。若脚本报告补丁键冲突或不支持的 YAML 布局，手动将 `rime/lua/ime_caret.lua` 复制到 Rime 用户目录的 lua 子目录，把 `lua_processor@*ime_caret` 放到该方案的 `engine/processors` 中、紧邻 `ascii_composer` 之前，再重新部署。已使用 1.0.0 的用户可直接运行新安装命令迁移旧版补丁。旧版备份仍保留供查阅。

自定义 Rime 用户目录时，安装命令需加 `--rime-dir`，IDE 的 **Help → Edit Custom VM Options** 也要加入 `-Dime.caret.rime.dir=绝对路径`，然后重启。Lua 从 Rime 读取实际用户目录，插件在该目录寻找 `ime-caret.state`。设置页会显示插件正在读取的位置。

## 状态行为

Windows 插件在 IDE 前台窗口所属的线程上读取 TSF 转换模式。切换到其他输入法，或小狼毫状态暂时不可读时，光标恢复原有颜色。Caps Lock 保持黄色优先。

macOS 上，包含鼠须管上游 [#1070](https://github.com/rime/squirrel/pull/1070) 的构建支持在焦点切换后直接查询状态。没有该接口的版本继续使用 Lua 的按键和状态变更上报，切回 IDE 可能仍需等到首次输入。系统自带输入法与其他第三方输入法的模式不在支持范围内。

macOS 从 1.1.0 升级时，请同时更新插件和 Lua，再从鼠须管菜单重新部署。安装命令会自动替换随 1.1.0 提供的原版 Lua，并保留自行修改过的 Lua 文件。

如果光标颜色闪烁，请检查是否有其他插件同时设置编辑器光标颜色。

## 构建

需要 JDK 25。Gradle Wrapper 默认下载 IDEA 2026.3.2，也可指定已安装的 263 版 IDE，例如 `-PlocalIde="C:\Program Files\JetBrains\IntelliJ IDEA 2026.3.2"`。

```powershell
# Windows
.\gradlew.bat check buildPlugin verifyPluginStructure
```

```sh
# macOS
./gradlew check buildPlugin verifyPluginStructure
```

构建产物是 `build/distributions/ime-caret-1.2.0-preview.3.zip`。Windows 内网环境也可使用 `build.ps1` 通过本地 IDE 库离线打包，例如 `.\build.ps1 -IdeaHome 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.3.2' -JavaHome 'C:\Java\jdk-25'`，产出的 JAR 位于 `dist/` 下。

配置脚本的回归测试使用 `python3 -m unittest discover -s tests`（Windows 可用 py -3）。Lua 上报测试使用 `lua tests/test_rime_reporter.lua <空的临时目录>`。
