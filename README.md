# IME Caret Color

根据输入法中英文状态自动改变 JetBrains IDE 编辑器光标颜色。

适配 **IDEA / WebStorm / DataGrip 2026.2**（build 262.x），兼容 **IdeaVim** 的 Normal / Insert 模式。

---

## 功能

| 状态 | 光标颜色 |
|---|---|
| 中文 | 红色 `#E53E3E` |
| 英文 | 绿色 `#2EC46B` |
| CapsLock 锁定 | 黄色 `#E8B31E`（优先级最高） |

| IdeaVim 模式 | 光标形状 |
|---|---|
| Insert | 竖线 |
| Normal | 块状 |

**分工原则**：插件只改颜色，形状由 IdeaVim 或主题决定。这样不会与 IdeaVim 争夺光标形状。

---

## 工作原理

```
小狼毫(Rime)               临时文件                       IDE 插件
─────────────         ─────────────────          ─────────────────
option_update    →    %TEMP%\rime_ime_state.txt  ←   轮询 40ms
notifier 事件          ascii=1 source=option         解析 ascii=
（Shift 切换时）                                      ↓
                                                CaretVisualAttributes
                                                （只替换 Color）
```

### 关键设计

**1. 即时性来自事件回调，不是轮询**

Rime 的 `option_update_notifier` 在 `ascii_mode` 真正切换**之后**触发，写入的必然是切换后的新值。插件侧 40ms 轮询只负责读取。

> 早期版本用 `lua_processor` 挂在 `ascii_composer` 之前，读到的是**按键处理前**的旧值，导致状态永远滞后一拍。这是走过的弯路。

**2. 不修改配色方案**

使用平台原生 `Caret.setVisualAttributes()`，**不写任何 `.icls` 文件**。

- 安装：仅覆盖内存中的光标属性
- 卸载：光标立即恢复默认，**零残留**

**3. lua 的 func 兼容双签名**

```lua
function M.func(a, b)
    -- a 支持 :iter() → filter 模式，透传候选流
    -- a 不支持     → processor 模式，返回 kNoop(2) 放行
end
```

无论挂在 `filters` 还是 `processors` 都不会抛异常。

---

## 已知限制（无法解决）

**跨窗口状态不同步**：IDE 内是英文、其他窗口切到中文、再切回 IDE 时，光标会显示红色，直到按一次键才校正。

原因：
1. 小狼毫按**窗口**分别记录中英状态
2. Rime lua **不提供窗口焦点回调**（`rime.dll` 中无 `focus_in` / `focus_out` 符号）
3. 尝试用 `update_notifier` 绕过，但它拿到的 context 不一定是当前窗口的，反而把正确值刷成错误值，已回退
4. `WeaselNamedPipe` 使用 Boost.Serialization 私有协议（`text_wiarchive`），无文档，不可靠

**IDE 内的 Shift 切换是即时生效的**，这覆盖绝大多数场景。

---

## 安装

### 1. 编译插件

```powershell
pwsh -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

产物：`dist\ime-caret-1.0.0.jar`

> `build.ps1` 直接调用 IDE 自带 JBR 的 `javac` + 平台 jar 编译，**不依赖 Gradle 和外网**。
> 若需标准 Gradle 构建，用 `build.gradle.kts`（需 Gradle 8.5+ 与 IntelliJ Platform Plugin 2.9.0）。

### 2. 安装到 IDE

`Settings → Plugins → 齿轮 → Install Plugin from Disk...` → 选择 `ime-caret-1.0.0.jar` → 重启

**三个 IDE 装同一个 jar。**

或直接复制到插件目录（需先关闭 IDE）：

```
%APPDATA%\JetBrains\IntelliJIdea2026.2\plugins\ime-caret-1.0.0.jar
%APPDATA%\JetBrains\WebStorm2026.2\plugins\ime-caret-1.0.0.jar
%APPDATA%\JetBrains\DataGrip2026.2\plugins\ime-caret-1.0.0.jar
```

### 3. 安装小狼毫侧上报

```powershell
pwsh -NoProfile -ExecutionPolicy Bypass -File .\rime\install-rime.ps1
```

然后 **右键小狼毫托盘图标 → 重新部署**。

验证：切换中英文后，`%TEMP%\rime_ime_state.txt` 内容应在 `ascii=1` / `ascii=0` 之间变化。

---

## 卸载

### 插件

`Settings → Plugins → IME Caret Color → Uninstall`，重启即可。
不产生任何配置文件，无需清理。

### 小狼毫侧

```powershell
pwsh -NoProfile -ExecutionPolicy Bypass -File .\rime\uninstall-rime.ps1
```

或手动：

1. 删除 `%APPDATA%\Rime\lua\ime_state.lua`
2. 从 `rime_ice.schema.yaml` 的 `filters:` 列表删除 `- "lua_filter@*ime_state"`
3. 重新部署

---

## 重要注意事项

### ⚠️ 与 Smart Input Pro 冲突

**必须停用 Smart Input Pro**（`Settings → Plugins`）。

两者都调用 `Caret.setVisualAttributes()`，后执行者覆盖前者。实测表现为"颜色闪烁"或"只有某个模式不生效"。

### ⚠️ 部署只能用托盘菜单

`WeaselDeployer.exe /re deploy` 命令行方式在部分环境下会**产生僵尸进程并返回 exit=1**，导致后续部署全部失败（互斥体被占用）。

**必须右键托盘图标 → 重新部署。** 若出现"部署无效"，先用任务管理器检查是否有卡住的 `WeaselDeployer.exe`。

### ⚠️ 修改配置后必须重新部署

Rime 的配置改动不会自动生效，且 `build/` 下的编译产物不会自动重建。

**不要手动删除 `build/` 目录下的文件** —— 命令行部署不可靠时，删了就无法重建。

---

## 源码结构

```
ime-caret/
├── build.gradle.kts              # 标准 Gradle 构建（可选）
├── build.ps1                     # 无 Gradle 构建脚本（推荐，离线可用）
├── gradle.properties
├── settings.gradle.kts
├── README.md
├── src/main/
│   ├── java/local/imecaret/
│   │   ├── ImeCaretService.java          # 核心：管理光标外观
│   │   ├── ImeCaretStartupActivity.java  # 启动时多次重试 attach
│   │   ├── ImeStateService.java          # 状态服务接口
│   │   ├── ImeStateServiceImpl.java      # 轮询并解析状态文件
│   │   ├── ImeState.java                 # 状态枚举
│   │   ├── VimModeBridge.java            # 反射读 IdeaVim 模式（软依赖）
│   │   └── ImeCaretConfigurable.java     # 设置页
│   └── resources/META-INF/plugin.xml
└── rime/
    ├── lua/ime_state.lua         # 状态上报
    ├── install-rime.ps1
    └── uninstall-rime.ps1
```

### 关键类说明

**`ImeCaretService`** — 核心逻辑

- 只替换 `CaretVisualAttributes` 的 `Color`，保留 `Shape` / `Weight` / `Thickness`
- 200ms 定时校正，抢回被其他插件覆盖的颜色
- 光标位置变化时二次 `invokeLater` 设置，抢占执行顺序

**`ImeCaretStartupActivity`** — 启动初始化

项目打开时编辑器往往尚未创建完毕，因此做 12 次 × 500ms 重试。

> 早期 bug：只调用一次 `applyToAll()`，且遍历的是 `caretListeners`（启动时为空），导致已存在的编辑器永远不被着色。修复方式是主动枚举 `EditorFactory.getAllEditors()`。

**`VimModeBridge`** — IdeaVim 桥接

通过反射调用，未安装 IdeaVim 时全部降级为"当作 Insert 模式"，插件照常加载。

```java
// 优先 IjVimEditorKt.getVim(Editor)，回退 VimInjector.getEditor(Editor)
// Mode 是接口，实现类名为 Insert / Normal / Visual ...
```

**`ImeStateServiceImpl`** — 状态读取

40ms 轮询，只在文件 mtime 变化时读取。解析时按空白分词，能正确处理 `ascii=1 source=option ts=123` 这类带附加字段的格式。

---

## 开发备注

### 调试日志

`ImeCaretService.DEBUG_LOG` 改为 `true` 后，IDE 日志中会输出：

```
[IME-CARET DEBUG] applyTo offset=112 state=ENGLISH color=GREEN shape=BLOCK
                  vim=vim-absent capsLock=false imeState=ENGLISH
                  ticks=65 applied=65 errs=0 editors=11
```

查看位置：`%LOCALAPPDATA%\JetBrains\<IDE>\log\idea.log`

### 编译环境

- 编译器：IDE 自带 JBR（`jbr\bin\javac.exe`），JDK 21+
- 依赖：IDEA 安装目录 `lib\*.jar`（约 429 个）
- **无需外网**，`build.ps1` 直接引用本地 jar

### 已核实的关键 API

| API | 位置 |
|---|---|
| `CaretVisualAttributes(Color, Weight, Shape, float)` | `intellij.platform.editor.ui.jar` |
| `Caret.getVisualAttributes()` / `setVisualAttributes()` | 同上 |
| `EditorFactory.getAllEditors()` | 同上 |
| `EditorFactory.addEditorFactoryListener(l, disposable)` | 同上 |
| `IjVimEditorKt.getVim(Editor)` | IdeaVim `vim-engine.jar` |
| `FormBuilder.createFormBuilder()` | `intellij.platform.ide.jar` |

> 注意：`FormBuilder` **没有** `addLabel(String)` 方法，要用 `addComponent(new JBLabel(...))`。

---

*版本 1.0.0 · 2026-12*
