package local.imecaret;

import com.intellij.openapi.diagnostic.Logger;
import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

final class SquirrelFocusProbe implements AutoCloseable {
    private static final Logger LOG = Logger.getInstance(SquirrelFocusProbe.class);
    private static final String FRAMEWORKS = "/System/Library/Frameworks/";
    private static final String HIT_TOOLBOX = FRAMEWORKS
            + "Carbon.framework/Versions/A/Frameworks/HIToolbox.framework/HIToolbox";
    private static final int UTF8 = 0x08000100;
    private static final int DELIVER_IMMEDIATELY = 4;
    private static final Duration REQUEST_DELAY = Duration.ofMillis(100);
    private static final Duration REPLY_WINDOW = Duration.ofMillis(250);

    public interface CoreFoundation extends Library {
        Pointer CFNotificationCenterGetDistributedCenter();
        void CFNotificationCenterAddObserver(Pointer center, Pointer observer, Notification callback,
                                              Pointer name, Pointer object, int suspensionBehavior);
        void CFNotificationCenterRemoveEveryObserver(Pointer center, Pointer observer);
        void CFNotificationCenterPostNotification(Pointer center, Pointer name, Pointer object,
                                                   Pointer userInfo, byte deliverImmediately);
        Pointer CFStringCreateWithCString(Pointer allocator, String value, int encoding);
        byte CFStringGetCString(Pointer string, byte[] buffer, long length, int encoding);
        void CFRelease(Pointer object);
    }

    public interface TextInputSources extends Library {
        Pointer TISCopyCurrentKeyboardInputSource();
        Pointer TISGetInputSourceProperty(Pointer source, Pointer property);
    }

    public interface Notification extends Callback {
        void invoke(Pointer center, Pointer observer, Pointer name, Pointer object, Pointer userInfo);
    }

    private record Request(Instant activation, Instant sent) {}
    private record Reply(Instant activation, ImeState state) {}

    private final CoreFoundation cf = Native.load(FRAMEWORKS + "CoreFoundation.framework/CoreFoundation", CoreFoundation.class);
    private final TextInputSources tis = Native.load(HIT_TOOLBOX, TextInputSources.class);
    private final Pointer sourceId = NativeLibrary.getInstance(HIT_TOOLBOX)
            .getGlobalVariableAddress("kTISPropertyInputSourceID").getPointer(0);
    private final Pointer center = cf.CFNotificationCenterGetDistributedCenter();
    private final Memory observer = new Memory(1);
    private final Notification callback = this::onReply;
    private final Pointer requestName;
    private volatile Request request;
    private volatile Reply reply;
    private boolean closed;

    static SquirrelFocusProbe open() {
        try {
            return new SquirrelFocusProbe();
        } catch (LinkageError | RuntimeException e) {
            LOG.warn("Could not initialize the Squirrel focus query", e);
            return null;
        }
    }

    private SquirrelFocusProbe() {
        var responseName = string("SquirrelASCIIModeResponse");
        try {
            requestName = string("SquirrelGetASCIIModeNotification");
            try {
                cf.CFNotificationCenterAddObserver(center, observer, callback, responseName, null, DELIVER_IMMEDIATELY);
            } catch (LinkageError | RuntimeException error) {
                cf.CFRelease(requestName);
                throw error;
            }
        } finally {
            cf.CFRelease(responseName);
        }
    }

    synchronized ImeState read(Instant activation, Instant now) {
        if (closed || now.isBefore(activation.plus(REQUEST_DELAY))) {
            return ImeState.UNKNOWN;
        }
        Reply latest = reply;
        if (latest != null && activation.equals(latest.activation)) {
            if (isSquirrelSelected()) {
                return latest.state;
            }
            reply = null;
            request = null;
            return ImeState.UNKNOWN;
        }
        Request pending = request;
        Instant retryAt = activation.plus(REQUEST_DELAY).plus(REPLY_WINDOW);
        boolean first = pending == null || !activation.equals(pending.activation);
        boolean retry = !first && pending.sent.isBefore(retryAt) && !now.isBefore(retryAt);
        if ((first || retry) && !now.isAfter(retryAt.plus(REPLY_WINDOW)) && isSquirrelSelected()) {
            request = new Request(activation, now);
            cf.CFNotificationCenterPostNotification(center, requestName, null, null, (byte) 1);
        }
        return ImeState.UNKNOWN;
    }

    private boolean isSquirrelSelected() {
        var source = tis.TISCopyCurrentKeyboardInputSource();
        if (source == null) {
            return false;
        }
        try {
            String id = text(tis.TISGetInputSourceProperty(source, sourceId));
            return id.equals("im.rime.inputmethod.Squirrel") || id.startsWith("im.rime.inputmethod.Squirrel.");
        } finally {
            cf.CFRelease(source);
        }
    }

    private void onReply(Pointer center, Pointer observer, Pointer name, Pointer object, Pointer info) {
        Request pending = request;
        if (pending == null || Instant.now().isAfter(pending.sent.plus(REPLY_WINDOW))) {
            return;
        }
        ImeState state = switch (text(object)) {
            case "ascii" -> ImeState.ENGLISH;
            case "nascii" -> ImeState.CHINESE;
            default -> ImeState.UNKNOWN;
        };
        if (state != ImeState.UNKNOWN) {
            reply = new Reply(pending.activation, state);
        }
    }

    private Pointer string(String value) {
        Pointer pointer = cf.CFStringCreateWithCString(null, value, UTF8);
        if (pointer == null) {
            throw new IllegalStateException("Could not allocate a Core Foundation string");
        }
        return pointer;
    }

    private String text(Pointer value) {
        byte[] buffer = new byte[128];
        if (value == null || cf.CFStringGetCString(value, buffer, buffer.length, UTF8) == 0) {
            return "";
        }
        int end = 0;
        while (buffer[end] != 0) {
            end++;
        }
        return new String(buffer, 0, end, StandardCharsets.UTF_8);
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        request = null;
        cf.CFNotificationCenterRemoveEveryObserver(center, observer);
        cf.CFRelease(requestName);
    }
}
