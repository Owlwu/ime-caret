package local.imecaret;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CapsLockTest {
    @Test
    public void windowsUsesLockStateEvenAfterKeyRelease() {
        assertFalse(CapsLock.windowsEnabled((short) 0));
        assertTrue(CapsLock.windowsEnabled((short) 0x8001));
        assertTrue(CapsLock.windowsEnabled((short) 1));
        assertFalse(CapsLock.windowsEnabled((short) 0x8000));
    }
}
