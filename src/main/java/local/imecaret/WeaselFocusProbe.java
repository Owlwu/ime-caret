package local.imecaret;

import com.intellij.openapi.diagnostic.Logger;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser.HHOOK;
import com.sun.jna.platform.win32.WinUser.HOOKPROC;
import com.sun.jna.platform.win32.WinUser.MSG;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class WeaselFocusProbe implements AutoCloseable {
    private static final Logger LOG = Logger.getInstance(WeaselFocusProbe.class);
    private static final int WH_GETMESSAGE = 3;
    private static final int HC_ACTION = 0;
    private static final int PM_REMOVE = 1;
    private static final int VK_CAPITAL = 0x14;
    private static final long MAX_SAMPLE_AGE = TimeUnit.MILLISECONDS.toNanos(250);

    public interface WindowMessages extends StdCallLibrary {
        boolean PostMessageW(HWND window, int message, WPARAM wParam, LPARAM lParam);
        short GetKeyState(int virtualKey);
    }

    public interface GetMessageHook extends HOOKPROC {
        LRESULT invoke(int code, WPARAM removed, LPARAM message);
    }

    private record Target(HWND window, Instant activation) {}
    private record Request(Target target, int id, long sentAt) {}
    private record Reply(Target target, ImeState state, long readAt) {}

    private final User32 user = User32.INSTANCE;
    private final WindowMessages messages = Native.load("user32", WindowMessages.class);
    private final WeaselTsfState tsf = new WeaselTsfState();
    private final int message = user.RegisterWindowMessage("local.imecaret.ReadWeaselTsfState");
    private final int processId = (int) ProcessHandle.current().pid();
    private final GetMessageHook callback = this::onMessage;
    private final AtomicReference<Request> pending = new AtomicReference<>();
    private volatile Reply reply;
    private HHOOK hook;
    private int hookThread;
    private int nextRequestId;
    private boolean closed;
    private boolean hookErrorLogged;
    private boolean readErrorLogged;

    static WeaselFocusProbe open() {
        try {
            return new WeaselFocusProbe();
        } catch (LinkageError | RuntimeException e) {
            LOG.warn("Could not initialize the Weasel TSF query", e);
            return null;
        }
    }

    private WeaselFocusProbe() {
        if (message == 0) {
            throw new IllegalStateException("Could not register the Weasel TSF query message");
        }
    }

    synchronized ImeState read(Instant activation) {
        HWND foreground = user.GetForegroundWindow();
        if (closed || foreground == null) {
            return ImeState.UNKNOWN;
        }
        var owner = new IntByReference();
        int thread = user.GetWindowThreadProcessId(foreground, owner);
        if (thread == 0 || owner.getValue() != processId || !hookThread(thread)) {
            return ImeState.UNKNOWN;
        }

        var target = new Target(foreground, activation);
        Request previous = pending.get();
        long now = System.nanoTime();
        // A window can discard a posted message during a focus or modal transition.
        if (previous == null || !target.equals(previous.target()) || now - previous.sentAt() > MAX_SAMPLE_AGE) {
            var request = new Request(target, ++nextRequestId, now);
            pending.set(request);
            if (!messages.PostMessageW(foreground, message, new WPARAM(request.id()), new LPARAM(0))) {
                pending.compareAndSet(request, null);
            }
        }
        Reply latest = reply;
        return latest != null && target.equals(latest.target()) && System.nanoTime() - latest.readAt() <= MAX_SAMPLE_AGE
                ? latest.state() : ImeState.UNKNOWN;
    }

    private boolean hookThread(int thread) {
        if (hook != null && thread == hookThread) {
            return true;
        }
        if (!removeHook()) {
            return false;
        }
        // TSF is thread-local. Queue the read on our own window's native message thread.
        hook = user.SetWindowsHookEx(WH_GETMESSAGE, callback, null, thread);
        if (hook == null) {
            if (!hookErrorLogged) {
                hookErrorLogged = true;
                LOG.warn("Could not observe the IDEA window's Windows messages (error " + Native.getLastError() + ")");
            }
            return false;
        }
        hookThread = thread;
        return true;
    }

    private LRESULT onMessage(int code, WPARAM removed, LPARAM payload) {
        Request request = pending.get();
        if (request != null && code == HC_ACTION && removed.intValue() == PM_REMOVE) {
            var pointer = new Pointer(payload.longValue());
            if (pointer.getInt(Native.POINTER_SIZE) == message) {
                MSG msg = Structure.newInstance(MSG.class, pointer);
                msg.read();
                if (msg.wParam.intValue() == request.id() && request.target().window().equals(msg.hWnd)) {
                    complete(request);
                }
            }
        }
        return user.CallNextHookEx(null, code, removed, payload);
    }

    private void complete(Request request) {
        ImeState state = ImeState.UNKNOWN;
        try {
            if (request.target().window().equals(user.GetForegroundWindow())) {
                // GetKeyState tracks the input queue of the calling window thread.
                state = CapsLock.windowsEnabled(messages.GetKeyState(VK_CAPITAL))
                        ? ImeState.CAPS_LOCK : tsf.read();
            }
        } catch (LinkageError | RuntimeException e) {
            if (!readErrorLogged) {
                readErrorLogged = true;
                LOG.warn("Could not read the Weasel TSF state", e);
            }
        } finally {
            if (pending.compareAndSet(request, null)) {
                reply = new Reply(request.target(), state, System.nanoTime());
            }
        }
    }

    private boolean removeHook() {
        if (hook != null && !user.UnhookWindowsHookEx(hook)) {
            LOG.warn("Could not remove the Weasel window message hook (error " + Native.getLastError() + ")");
            return false;
        }
        hook = null;
        pending.set(null);
        reply = null;
        return true;
    }

    @Override
    public synchronized void close() {
        closed = true;
        pending.set(null);
        removeHook();
    }
}
