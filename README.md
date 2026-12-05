# IME Caret Color

在 JetBrains 编辑器里用光标颜色显示 Rime 的中英文模式。支持 Windows 小狼毫（Weasel）和 macOS 鼠须管（Squirrel）。两个平台安装同一个插件 ZIP，并使用同一个 Rime Lua 脚本。

| 状态 | 颜色 |
| --- | --- |
| Rime 中文 | 红色 |
| Rime 英文 | 绿色 |
| Caps Lock | 黄色，优先显示 |
| 等待当前会话上报 | 编辑器原有颜色 |

插件保留 IdeaVim 或编辑器决定的光标形状和粗细，只在内存中修改光标外观。

## 环境

- JetBrains IDE 2026.2（build 262）。Gradle 构建以 IntelliJ IDEA 2026.2.1 SDK 为基准。
- Windows 上的小狼毫或 macOS 上的鼠须管，且已启用 librime-lua。安装脚本默认修改雾凇拼音（方案 ID 为 rime_ice）。使用其他方案时传入实际的方案 ID。
- 自动修改 Rime 配置需要 Python 3.9 或以上。Rime 部署完成后，插件和 Lua 脚本运行均无需 Python。

## 安装

1. 从 [构建](#构建) 获取插件 ZIP，在 JetBrains 的 **Settings → Plugins → Install Plugin from Disk** 中安装并重启。
2. 在仓库根目录运行对应平台的安装命令。
3. 从小狼毫托盘菜单或鼠须管输入法菜单选择 **重新部署**。切回 IDE，在编辑器里按键或切换 Rime 中英文，确认颜色随状态变化。

### Windows（优先支持）

文件默认位于 `%APPDATA%\Rime`。PowerShell 命令如下。

```powershell
.\rime\install-rime.ps1
# 使用其他方案或数据目录
.\rime\install-rime.ps1 -Schema luna_pinyin -RimeDir 'D:\Rime'
```

如果 PowerShell 阻止脚本运行，也可以直接执行 `py -3 rime/configure.py install`。卸载上报时运行 `.\rime\uninstall-rime.ps1`（使用与安装相同的参数），然后重新部署。

### macOS

文件默认位于 `~/Library/Rime`。终端命令如下。

```sh
python3 rime/configure.py install
# 卸载上报
python3 rime/configure.py uninstall
```

自动安装只修改目标方案的补丁条目，保留首次改动前的 `.ime-caret.bak`，重复安装和卸载都会保留之后对其他条目的修改。若脚本报告补丁键冲突或不支持的 YAML 布局，手动将 `rime/lua/ime_caret.lua` 复制到 Rime 用户目录的 lua 子目录，把 `lua_processor@*ime_caret` 放到该方案的 `engine/processors` 中、紧邻 `ascii_composer` 之前，再重新部署。已使用 1.0.0 的用户可直接运行新安装命令迁移旧版补丁。旧版备份仍保留供查阅。

自定义 Rime 用户目录时，安装命令需加 `--rime-dir`，IDE 的 **Help → Edit Custom VM Options** 也要加入 `-Dime.caret.rime.dir=绝对路径`，然后重启。Lua 从 Rime 读取实际用户目录，插件在该目录寻找 `ime-caret.state`。设置页会显示插件正在读取的位置。

## 状态行为

Windows 的小狼毫 0.17.0 在 TSF 输入线程获得焦点时会发送内部查询。Lua 使用该事件上报模式和客户端可执行文件名，IDE 只接收自己的上报。即便小狼毫比 IDE 稍早收到焦点事件，也可以直接恢复颜色。没有这类上报时，光标保持原色，等候当前客户端的下一次有效状态。插件不会模拟按键或切换输入法模式。

macOS 上，包含鼠须管上游 [#1070](https://github.com/rime/squirrel/pull/1070) 的构建支持在焦点切换后直接查询状态。没有该接口的版本继续使用 Lua 的按键和状态变更上报，切回 IDE 可能仍需等到首次输入。系统自带输入法与其他第三方输入法的模式不在支持范围内。

从 1.1.0 升级时，请同时安装 1.1.1 插件和新版 Lua，再从 Rime 菜单重新部署。安装命令会自动替换随 1.1.0 提供的原版 Lua，并保留自行修改过的 Lua 文件。

如果光标颜色闪烁，请检查是否有其他插件同时设置编辑器光标颜色。

## 构建

需要 JDK 25。Gradle Wrapper 默认下载 IDEA 2026.2.1，也可指定已安装的 262 版 IDE，例如 `-PlocalIde="/Applications/IntelliJ IDEA.app"`。

```powershell
# Windows
.\gradlew.bat check buildPlugin verifyPluginStructure
```

```sh
# macOS
./gradlew check buildPlugin verifyPluginStructure
```

构建产物是 `build/distributions/ime-caret-1.1.1.zip`。Windows 内网环境也可使用 `build.ps1` 通过本地 IDE 库离线打包，例如 `.\build.ps1 -IdeaHome 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.1' -JavaHome 'C:\Java\jdk-25'`，产出的 JAR 位于 `dist/` 下。

配置脚本的回归测试使用 `python3 -m unittest discover -s tests`（Windows 可用 py -3）。Lua 上报测试使用 `lua tests/test_rime_reporter.lua <空的临时目录>`。
