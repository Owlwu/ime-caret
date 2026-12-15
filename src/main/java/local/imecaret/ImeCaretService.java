package local.imecaret;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationActivationListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.CaretVisualAttributes;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.openapi.util.SystemInfo;
import org.jetbrains.annotations.NotNull;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.beans.PropertyChangeListener;
import java.time.Instant;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class ImeCaretService implements Disposable {
    private static final Logger LOG = Logger.getInstance(ImeCaretService.class);
    private static final Color CHINESE = new Color(0xE53E3E);
    private static final Color ENGLISH = new Color(0x2EC46B);
    private static final Color CAPS_LOCK = new Color(0xE8B31E);
    private static final long POLL_MS = 50;

    private final RimeStateFile stateFile = SystemInfo.isMac ? new RimeStateFile(RimeStateFile.defaultPath()) : null;
    private final Map<Caret, Appearance> appearances = new IdentityHashMap<>();
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
    private final PropertyChangeListener windowListener = ignored -> queueRefresh();
    private boolean started;
    private SquirrelFocusProbe squirrel;
    private WeaselFocusProbe weasel;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "ime-caret-poller");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Instant activated;
    private volatile Sample sample = new Sample(null, ImeState.UNKNOWN);
    private volatile boolean disposed;
    private int ticks;

    private record Sample(Instant activation, ImeState state) {}

    private record Appearance(CaretVisualAttributes original, CaretVisualAttributes applied) {}

    synchronized void start() {
        if (disposed || started) {
            return;
        }
        started = true;
        focusManager.addPropertyChangeListener("focusedWindow", windowListener);
        var app = ApplicationManager.getApplication();
        app.getMessageBus().connect(this).subscribe(ApplicationActivationListener.TOPIC, new ApplicationActivationListener() {
            @Override
            public void applicationActivated(@NotNull IdeFrame frame) {
                activated = Instant.now();
                queueRefresh();
            }

            @Override
            public void applicationDeactivated(@NotNull IdeFrame frame) {
                activated = null;
                queueRefresh();
            }
        });
        if (app.isActive()) {
            activated = Instant.now();
        }
        executor.scheduleWithFixedDelay(new Runnable() {
            private BooleanSupplier caps;

            @Override
            public void run() {
                if (caps == null) {
                    caps = CapsLock.detector();
                    initializeProbe();
                }
                poll(caps);
            }
        }, 0, POLL_MS, TimeUnit.MILLISECONDS);
    }

    private synchronized void initializeProbe() {
        if (disposed) {
            return;
        }
        if (SystemInfo.isWindows) {
            weasel = WeaselFocusProbe.open();
        } else if (SystemInfo.isMac) {
            squirrel = SquirrelFocusProbe.open();
        }
    }

    private ImeState readMode(Instant since) {
        if (weasel != null) {
            return weasel.read(since);
        }
        if (stateFile == null) {
            return ImeState.UNKNOWN;
        }
        ImeState mode = stateFile.readSince(since);
        return mode == ImeState.UNKNOWN && squirrel != null ? squirrel.read(since, Instant.now()) : mode;
    }

    private void poll(BooleanSupplier caps) {
        try {
            Instant since = activated;
            ImeState next = ImeState.UNKNOWN;
            if (since != null) {
                next = readMode(since);
                if (weasel == null && caps.getAsBoolean()) {
                    next = ImeState.CAPS_LOCK;
                }
            }
            if (since != activated || disposed) {
                return;
            }
            Sample previous = sample;
            if (since != previous.activation() || next != previous.state() || (since != null && ++ticks % 4 == 0)) {
                sample = new Sample(since, next);
                queueRefresh();
            }
        } catch (LinkageError | RuntimeException e) {
            LOG.warn("Could not refresh the input state", e);
        }
    }

    private void queueRefresh() {
        if (disposed || !refreshQueued.compareAndSet(false, true)) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            refreshQueued.set(false);
            if (!disposed) {
                refresh();
            }
        }, ModalityState.any(), ignored -> disposed);
    }

    private void refresh() {
        Sample latest = sample;
        ImeState current = activated != null && activated == latest.activation() ? latest.state() : ImeState.UNKNOWN;
        Color color = switch (current) {
            case CHINESE -> CHINESE;
            case ENGLISH -> ENGLISH;
            case CAPS_LOCK -> CAPS_LOCK;
            case UNKNOWN -> null;
        };
        Window window = focusManager.getFocusedWindow();
        if (color == null || window == null) {
            restoreOutside(null);
            return;
        }
        restoreOutside(window);
        for (var editor : EditorFactory.getInstance().getAllEditors()) {
            if (editor.isDisposed() || !editor.getContentComponent().isShowing()
                    || SwingUtilities.getWindowAncestor(editor.getContentComponent()) != window) {
                continue;
            }
            for (Caret caret : editor.getCaretModel().getAllCarets()) {
                apply(caret, color);
            }
        }
    }

    private void apply(Caret caret, Color color) {
        CaretVisualAttributes current = caret.getVisualAttributes();
        Appearance previous = appearances.get(caret);
        if (color.equals(current.getColor())) {
            if (previous != null && current != previous.applied()) {
                appearances.remove(caret);
            }
            return;
        }
        CaretVisualAttributes original = previous != null && current == previous.applied()
                ? previous.original() : current;
        var applied = new CaretVisualAttributes(color, current.getWeight(), current.getShape(), current.getThickness());
        caret.setVisualAttributes(applied);
        appearances.put(caret, new Appearance(original, applied));
    }

    private void restoreOutside(Window window) {
        Iterator<Map.Entry<Caret, Appearance>> entries = appearances.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            Caret caret = entry.getKey();
            Appearance appearance = entry.getValue();
            if (caret.isValid()) {
                Window owner = SwingUtilities.getWindowAncestor(caret.getEditor().getContentComponent());
                if (window != null && window == owner) {
                    continue;
                }
                if (caret.getVisualAttributes() == appearance.applied()) {
                    caret.setVisualAttributes(appearance.original());
                }
            }
            entries.remove();
        }
    }

    @Override
    public synchronized void dispose() {
        disposed = true;
        focusManager.removePropertyChangeListener("focusedWindow", windowListener);
        executor.shutdownNow();
        if (weasel != null) {
            weasel.close();
        }
        if (squirrel != null) {
            squirrel.close();
        }
        var app = ApplicationManager.getApplication();
        if (app.isDispatchThread()) {
            restoreOutside(null);
        } else if (!app.isDisposed()) {
            app.invokeLater(() -> restoreOutside(null), ModalityState.any());
        }
    }
}
