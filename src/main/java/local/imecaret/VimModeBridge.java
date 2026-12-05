package local.imecaret;

import com.intellij.openapi.editor.Editor;
import org.jetbrains.annotations.NotNull;

/**
 * 通过反射桥接 IdeaVim，避免形成硬依赖。
 *
 * 已核实 IdeaVim 2.27.1 的真实 API（反编译确认）：
 *   IjVimEditorKt.getVim(Editor)  -> VimEditor    <-- 最直接的入口
 *   VimEditor.getMode()           -> Mode (接口)
 *   Mode 的实现类为 Insert / Normal / Visual / Replace / Command ...
 *
 * 优先用 IjVimEditorKt，失败再退回 VimInjector.getEditor(Editor)。
 * 未安装 IdeaVim 时返回保守值，插件照常加载。
 */
public final class VimModeBridge {

    private static Boolean vimPresent;
    /** 记录反射失败原因，供诊断日志输出 */
    private static volatile String lastError = "";

    private VimModeBridge() {
    }

    public static String getLastError() {
        return lastError;
    }

    public static boolean isVimAvailable() {
        Boolean cached = vimPresent;
        if (cached != null) {
            return cached;
        }
        boolean present;
        try {
            Class.forName("com.maddyhome.idea.vim.api.VimEditor", false,
                    VimModeBridge.class.getClassLoader());
            present = true;
        } catch (Throwable t) {
            present = false;
        }
        vimPresent = present;
        return present;
    }

    /**
     * 当前编辑器是否处于可输入状态（IdeaVim Insert 模式或未装 IdeaVim）。
     */
    public static boolean isInsertMode(@NotNull Editor editor) {
        if (!isVimAvailable()) {
            return true;
        }
        try {
            Object mode = readMode(editor);
            if (mode == null) {
                return true;
            }
            String simple = mode.getClass().getSimpleName();
            // 记录读到的模式名，便于日志诊断
            lastError = "mode=" + simple;
            return "Insert".equalsIgnoreCase(simple);
        } catch (Throwable t) {
            lastError = t.getClass().getSimpleName() + ":" + t.getMessage();
            return true;
        }
    }

    /** 供诊断：返回当前模式类名，读不到时返回原因。 */
    public static String describeMode(@NotNull Editor editor) {
        if (!isVimAvailable()) {
            return "vim-absent";
        }
        try {
            Object mode = readMode(editor);
            if (mode == null) {
                return "mode=null";
            }
            return "mode=" + mode.getClass().getSimpleName();
        } catch (Throwable t) {
            return "err=" + t.getClass().getSimpleName() + ":" + t.getMessage();
        }
    }

    private static Object readMode(@NotNull Editor editor) throws Exception {
        ClassLoader cl = VimModeBridge.class.getClassLoader();

        // 路径 1: IjVimEditorKt.getVim(Editor) —— 最直接
        try {
            Class<?> kt = Class.forName("com.maddyhome.idea.vim.newapi.IjVimEditorKt", true, cl);
            Object vimEditor = kt.getMethod("getVim", Editor.class).invoke(null, editor);
            if (vimEditor != null) {
                Object mode = vimEditor.getClass().getMethod("getMode").invoke(vimEditor);
                if (mode != null) {
                    return mode;
                }
            }
        } catch (Throwable ignored) {
            // 继续尝试路径 2
        }

        // 路径 2: VimInjector.getEditor(Editor)
        Class<?> ktClass = Class.forName("com.maddyhome.idea.vim.api.VimInjectorKt", true, cl);
        Object injector = ktClass.getMethod("getInjector").invoke(null);
        if (injector == null) {
            return null;
        }
        Class<?> injectorIface = Class.forName("com.maddyhome.idea.vim.api.VimInjector", true, cl);
        Object vimEditor = injectorIface.getMethod("getEditor", Editor.class)
                .invoke(injector, editor);
        if (vimEditor == null) {
            return null;
        }
        return vimEditor.getClass().getMethod("getMode").invoke(vimEditor);
    }
}
