package local.imecaret;

import org.jetbrains.annotations.NotNull;

/**
 * 全局输入法状态服务（应用级单例）。
 */
public interface ImeStateService {

    /** 当前原始 IME 中英文状态（不含 CapsLock 影响）。 */
    @NotNull
    ImeState getImeState();

    /** 状态变化回调。 */
    interface Listener {
        void onImeStateChanged(@NotNull ImeState newState);
    }

    void addListener(@NotNull Listener listener);

    void removeListener(@NotNull Listener listener);

    /** 主动触发一次重读（例如配置变更后）。 */
    void reload();

    /** 状态文件路径（供 UI 展示 / 排查）。 */
    @NotNull
    String getStateFilePath();
}
