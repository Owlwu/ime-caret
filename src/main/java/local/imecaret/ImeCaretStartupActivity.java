package local.imecaret;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 项目打开后初始化光标着色服务。
 *
 * 关键点：项目刚打开时编辑器往往尚未创建完毕，
 * 只调用一次 applyToAll() 通常会落空。
 * 因此在启动后的一段时间内做多次重试，
 * 之后由 EditorFactoryListener 接管新创建的编辑器。
 */
public class ImeCaretStartupActivity implements ProjectActivity {

    private static final int RETRIES = 12;
    private static final long DELAY_MS = 500;

    @Nullable
    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        ScheduledExecutorService ses = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ime-caret-startup");
            t.setDaemon(true);
            return t;
        });
        ses.scheduleWithFixedDelay(() -> {
            try {
                ApplicationManager.getApplication().invokeLater(() -> {
                    try {
                        ImeCaretService.getInstance().applyToAll();
                    } catch (Throwable ignored) {
                    }
                });
            } catch (Throwable ignored) {
            }
        }, 0, DELAY_MS, TimeUnit.MILLISECONDS);

        // 重试窗口结束后关闭该线程，避免长期空转
        ses.schedule(ses::shutdownNow, RETRIES * DELAY_MS, TimeUnit.MILLISECONDS);

        return Unit.INSTANCE;
    }
}
