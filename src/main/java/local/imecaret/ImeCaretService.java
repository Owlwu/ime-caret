package local.imecaret;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.CaretVisualAttributes;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.editor.event.EditorFactoryEvent;
import com.intellij.openapi.editor.event.EditorFactoryListener;
import org.jetbrains.annotations.NotNull;

import java.awt.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 应用级单例：把 IME / CapsLock / Vim 模式映射为原生光标外观。
 *
 * 使用平台的 CaretVisualAttributes（官方 API），因此：
 *   - 光标是原生绘制，像素级正确
 *   - 不写入任何 .icls 配色文件
 *   - 插件卸载后光标自动恢复默认，无残留
 */
public class ImeCaretService implements Disposable {

    private static ImeCaretService instance;

    public static synchronized ImeCaretService getInstance() {
        if (instance == null) {
            instance = new ImeCaretService();
        }
        return instance;
    }

    private static final Color COLOR_CHINESE = new Color(0xE5, 0x3E, 0x3E);
    private static final Color COLOR_ENGLISH = new Color(0x2E, 0xC4, 0x6B);
    /** CapsLock 锁定：黄色（优先级最高） */
    private static final Color COLOR_CAPS = new Color(0xE8, 0xB3, 0x1E);

    /** 记录被本服务改过外观的编辑器，卸载时统一还原。 */
    private final Map<Editor, Boolean> touched = new ConcurrentHashMap<>();
    private final Map<Editor, CaretListener> caretListeners = new ConcurrentHashMap<>();

    private volatile boolean lastCapsLock = false;
    private java.util.concurrent.ScheduledExecutorService capsWatcher;

    /** 每个编辑器上次应用的状态签名，用于抑制重复日志。 */
    private final Map<Editor, String> lastSignature = new ConcurrentHashMap<>();

    /** 轮询诊断计数：ticks=轮询次数, applied=成功派发到 EDT 次数, errors=异常次数 */
    private volatile long watchTicks = 0;
    private volatile long watchApplied = 0;
    private volatile long watchErrors = 0;

    private ImeCaretService() {
        ImeStateService stateService = ApplicationManager.getApplication()
                .getService(ImeStateService.class);
        if (stateService != null) {
            stateService.addListener(s -> refreshAll());
        }

        EditorFactory factory = EditorFactory.getInstance();

        factory.addEditorFactoryListener(new EditorFactoryListener() {
            @Override
            public void editorCreated(@NotNull EditorFactoryEvent event) {
                attach(event.getEditor());
            }

            @Override
            public void editorReleased(@NotNull EditorFactoryEvent event) {
                detach(event.getEditor());
            }
        }, this);

        startCapsLockWatch();
    }

    /**
     * 后台轮询，承担两件事：
     *   1. CapsLock 在 Windows 上无可订阅事件，只能轮询检测翻转
     *   2. 周期性校正光标外观 —— IdeaVim 会在 modeChanged / focusGained
     *      等时机重设光标，那时光标位置没变，监听器收不到，
     *      必须靠定时校正夺回控制权
     *
     * 200ms 一轮，只做轻量比较，开销可忽略。
     */
    private void startCapsLockWatch() {
        capsWatcher = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ime-caret-caps-watch");
            t.setDaemon(true);
            return t;
        });
        capsWatcher.scheduleWithFixedDelay(() -> {
            try {
                lastCapsLock = isCapsLockOn();
                watchTicks++;
                ApplicationManager.getApplication().invokeLater(() -> {
                    watchApplied++;
                    refreshAll();
                });
            } catch (Throwable t) {
                watchErrors++;
            }
        }, 0, 200, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    public @NotNull ImeState getEffectiveState() {
        if (isCapsLockOn()) {
            return ImeState.CAPS_LOCK;
        }
        ImeStateService svc = ApplicationManager.getApplication().getService(ImeStateService.class);
        return svc == null ? ImeState.ENGLISH : svc.getImeState();
    }

    private boolean isCapsLockOn() {
        try {
            return Toolkit.getDefaultToolkit()
                    .getLockingKeyState(java.awt.event.KeyEvent.VK_CAPS_LOCK);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 诊断：默认不输出，仅供排查颜色异常时临时启用。 */
    private static final boolean DEBUG_LOG = false;

    /** 诊断：把实际判定结果写入 IDE 日志，用于排查颜色异常。 */
    public void debugLog(@NotNull String tag) {
        if (!DEBUG_LOG) {
            return;
        }
        try {
            boolean caps;
            String err = "";
            try {
                caps = Toolkit.getDefaultToolkit()
                        .getLockingKeyState(java.awt.event.KeyEvent.VK_CAPS_LOCK);
            } catch (Throwable t) {
                caps = false;
                err = " EX=" + t.getClass().getSimpleName() + ":" + t.getMessage();
            }
            ImeStateService svc = ApplicationManager.getApplication().getService(ImeStateService.class);
            String ime = svc == null ? "null" : svc.getImeState().name();
            // 二次复测：排除单次调用抖动
            String recheck;
            try {
                boolean c2 = Toolkit.getDefaultToolkit()
                        .getLockingKeyState(java.awt.event.KeyEvent.VK_CAPS_LOCK);
                recheck = String.valueOf(c2);
            } catch (Throwable t2) {
                recheck = "EX:" + t2.getClass().getSimpleName();
            }
            java.util.logging.Logger.getLogger("IMECaret")
                    .info("[IME-CARET DEBUG] " + tag
                            + " capsLock=" + caps
                            + " capsRecheck=" + recheck
                            + " imeState=" + ime
                            + " effective=" + getEffectiveState().name()
                            + " ticks=" + watchTicks
                            + " applied=" + watchApplied
                            + " errs=" + watchErrors
                            + " editors=" + caretListeners.size()
                            + err);
        } catch (Throwable ignored) {
        }
    }

    private void attach(@NotNull Editor editor) {
        if (editor.isDisposed() || caretListeners.containsKey(editor)) {
            return;
        }
        CaretListener listener = new CaretListener() {
            @Override
            public void caretPositionChanged(@NotNull CaretEvent e) {
                // 立刻设一次（绝大多数情况生效）
                applyTo(editor);
                // 再延后一轮，抢占 IdeaVim 在同一事件链中应用块光标之后的顺序
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (!editor.isDisposed()) {
                        applyTo(editor);
                    }
                });
            }
        };
        editor.getCaretModel().addCaretListener(listener);
        caretListeners.put(editor, listener);
        applyTo(editor);
    }

    private void detach(@NotNull Editor editor) {
        CaretListener l = caretListeners.remove(editor);
        if (l != null) {
            try {
                editor.getCaretModel().removeCaretListener(l);
            } catch (Throwable ignored) {
            }
        }
        restore(editor);
    }

    /** 还原为平台默认外观（卸载/释放时调用）。 */
    public void restore(@NotNull Editor editor) {
        touched.remove(editor);
        try {
            Caret caret = editor.getCaretModel().getCurrentCaret();
            if (caret != null && !editor.isDisposed()) {
                caret.setVisualAttributes(CaretVisualAttributes.getDefault());
            }
        } catch (Throwable ignored) {
        }
    }

    public void applyTo(@NotNull Editor editor) {
        // 注意：不能再判断 isShowing()。IDEA 启动初期编辑器尚未显示，
        // 若在此返回，后续轮询也不会重新 attach，颜色将永久不生效。
        if (editor.isDisposed()) {
            return;
        }
        try {
            Caret caret = editor.getCaretModel().getCurrentCaret();
            if (caret == null || !caret.isValid()) {
                return;
            }

            ImeState state = getEffectiveState();
            Color color = colorOf(state);

            // 只改颜色，形状/粗细沿用当前值（由 IdeaVim 或主题决定）
            CaretVisualAttributes current = caret.getVisualAttributes();
            CaretVisualAttributes.Shape shape = current != null
                    ? current.getShape()
                    : CaretVisualAttributes.Shape.DEFAULT;
            CaretVisualAttributes.Weight weight = current != null
                    ? current.getWeight()
                    : CaretVisualAttributes.Weight.NORMAL;
            float thickness = current != null ? current.getThickness() : 1.0f;

            // 颜色已经对了就不再重复设置，避免与 IdeaVim 无意义地互相覆盖
            if (current != null && color.equals(current.getColor())) {
                touched.put(editor, Boolean.TRUE);
                return;
            }

            String sig = state.name() + "|" + shape;
            String prev = lastSignature.put(editor, sig);
            if (!sig.equals(prev)) {
                debugLog("applyTo offset=" + caret.getOffset()
                        + " state=" + state.name()
                        + " color=" + colorName(state)
                        + " shape=" + shape
                        + " vim=" + VimModeBridge.describeMode(editor));
            }

            caret.setVisualAttributes(
                    new CaretVisualAttributes(color, weight, shape, thickness));
            touched.put(editor, Boolean.TRUE);
        } catch (Throwable ignored) {
        }
    }

    private @NotNull Color colorOf(@NotNull ImeState state) {
        switch (state) {
            case CHINESE:
                return COLOR_CHINESE;
            case CAPS_LOCK:
                return COLOR_CAPS;
            case ENGLISH:
            default:
                return COLOR_ENGLISH;
        }
    }

    /** 当前实际使用的颜色名，供诊断日志输出。 */
    private static @NotNull String colorName(@NotNull ImeState state) {
        switch (state) {
            case CHINESE:
                return "RED";
            case CAPS_LOCK:
                return "YELLOW(caps)";
            case ENGLISH:
            default:
                return "GREEN";
        }
    }

    private void refreshAll() {
        for (Editor editor : caretListeners.keySet()) {
            if (!editor.isDisposed()) {
                applyTo(editor);
            }
        }
    }

    /**
     * 供启动时调用：给已打开的所有编辑器套用颜色。
     *
     * 注意：不能只遍历 caretListeners —— 插件启动时编辑器可能早已存在，
     * editorCreated 从未触发过，此时该集合是空的。
     * 必须主动枚举 EditorFactory 中已有的全部编辑器。
     */
    public void applyToAll() {
        try {
            for (Editor editor : EditorFactory.getInstance().getAllEditors()) {
                attach(editor);
            }
        } catch (Throwable ignored) {
        }
        refreshAll();
    }

    @Override
    public void dispose() {
        java.util.concurrent.ScheduledExecutorService s = capsWatcher;
        if (s != null) {
            s.shutdownNow();
            capsWatcher = null;
        }
        for (Editor editor : caretListeners.keySet()) {
            detach(editor);
        }
        caretListeners.clear();
        touched.clear();
    }
}
