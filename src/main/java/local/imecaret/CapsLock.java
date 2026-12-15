package local.imecaret;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.SystemInfo;
import com.sun.jna.Library;
import com.sun.jna.Native;

import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.function.BooleanSupplier;

final class CapsLock {
    private static final Logger LOG = Logger.getInstance(CapsLock.class);
    private static final int COMBINED_SESSION_STATE = 0;
    private static final long MASK_ALPHA_SHIFT = 1L << 16;

    public interface CoreGraphics extends Library {
        long CGEventSourceFlagsState(int state);
    }

    static boolean windowsEnabled(short keyState) {
        // The low bit is the toggle, the high bit only indicates a held key.
        return (keyState & 1) != 0;
    }

    static BooleanSupplier detector() {
        if (SystemInfo.isMac) {
            try {
                var graphics = Native.load(
                        "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", CoreGraphics.class);
                return () -> (graphics.CGEventSourceFlagsState(COMBINED_SESSION_STATE) & MASK_ALPHA_SHIFT) != 0;
            } catch (LinkageError | RuntimeException e) {
                LOG.warn("Could not read the macOS Caps Lock state", e);
            }
        }
        return () -> {
            try {
                return Toolkit.getDefaultToolkit().getLockingKeyState(KeyEvent.VK_CAPS_LOCK);
            } catch (UnsupportedOperationException | SecurityException ignored) {
                return false;
            }
        };
    }
}
