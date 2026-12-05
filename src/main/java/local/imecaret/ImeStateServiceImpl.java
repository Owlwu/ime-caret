package local.imecaret;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 通过轮询小狼毫上报的状态文件来获知中英文状态。
 *
 * 状态文件内容约定（由 rime lua 侧写入）：
 *   ascii=<0|1>
 * 只读文件，绝不写入，保证卸载后无残留。
 */
public class ImeStateServiceImpl implements ImeStateService {

    private static final Logger LOG = Logger.getInstance(ImeStateServiceImpl.class);

    /** 小狼毫侧约定的状态文件路径。 */
    private static final String STATE_FILE =
            System.getProperty("java.io.tmpdir") + "\\rime_ime_state.txt";

    /** 轮询间隔。40ms 足够跟手且开销可忽略（只 stat 一次）。 */
    private static final long POLL_MS = 40;

    private final AtomicReference<ImeState> currentState =
            new AtomicReference<>(ImeState.ENGLISH);

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private volatile long lastModified = -1L;
    private volatile ScheduledExecutorService executor;

    public ImeStateServiceImpl() {
        startPolling();
    }

    private void startPolling() {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ime-caret-state-poller");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY);
            return t;
        });
        executor.scheduleWithFixedDelay(this::pollOnce, 0, POLL_MS, TimeUnit.MILLISECONDS);
    }

    private void pollOnce() {
        try {
            Path path = Paths.get(STATE_FILE);
            if (!Files.isReadable(path)) {
                return;
            }
            long mod = Files.getLastModifiedTime(path).toMillis();
            if (mod == lastModified) {
                return;
            }
            lastModified = mod;

            String content = Files.readString(path, StandardCharsets.UTF_8).trim();
            boolean ascii = parseAscii(content);
            ImeState parsed = ascii ? ImeState.ENGLISH : ImeState.CHINESE;

            ImeState old = currentState.getAndSet(parsed);
            if (old != parsed) {
                notifyListeners(parsed);
            }
        } catch (NoSuchFileException ignored) {
            // 输入法未上报，保持当前状态
        } catch (IOException e) {
            LOG.debug("读取 IME 状态文件失败: " + e.getMessage());
        } catch (Throwable t) {
            LOG.debug("IME 状态轮询异常", t);
        }
    }

    /**
     * 解析状态文件。
     *
     * 支持格式：
     *   ascii=1
     *   ascii=1 source=option ts=1764900000
     *   ascii: true
     *   1
     *
     * 文件中可能带 source / ts 等附加字段，因此按空白分词后
     * 只取 ascii 一项，不能把整行当成值。
     */
    private boolean parseAscii(@NotNull String content) {
        for (String line : content.split("\\R")) {
            String s = line.trim().toLowerCase();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            // 按空白切分，找 ascii=xxx 那个 token
            for (String token : s.split("\\s+")) {
                String val = null;
                if (token.startsWith("ascii=")) {
                    val = token.substring("ascii=".length());
                }
                else if (token.startsWith("ascii:")) {
                    val = token.substring("ascii:".length());
                }
                else if (token.equals("1") || token.equals("0")
                        || token.equals("true") || token.equals("false")
                        || token.equals("on") || token.equals("off")) {
                    val = token;
                }
                if (val == null) {
                    continue;
                }
                if (val.equals("1") || val.equals("true") || val.equals("on")) {
                    return true;
                }
                if (val.equals("0") || val.equals("false") || val.equals("off")) {
                    return false;
                }
            }
        }
        return false;
    }

    private void notifyListeners(@NotNull ImeState state) {
        ApplicationManager.getApplication().invokeLater(() -> {
            for (Listener l : listeners) {
                try {
                    l.onImeStateChanged(state);
                } catch (Throwable t) {
                    LOG.debug("IME 状态监听器异常", t);
                }
            }
        });
    }

    @NotNull
    @Override
    public ImeState getImeState() {
        return currentState.get();
    }

    @Override
    public void addListener(@NotNull Listener listener) {
        listeners.add(listener);
    }

    @Override
    public void removeListener(@NotNull Listener listener) {
        listeners.remove(listener);
    }

    @Override
    public void reload() {
        lastModified = -1L;
    }

    @NotNull
    @Override
    public String getStateFilePath() {
        return STATE_FILE;
    }
}
