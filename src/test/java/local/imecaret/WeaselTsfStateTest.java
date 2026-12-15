package local.imecaret;

import com.sun.jna.platform.win32.Guid.GUID;
import org.junit.Test;

import static org.junit.Assert.*;

public class WeaselTsfStateTest {
    @Test
    public void readsWeaselClassIdFromNativeProfileLayout() {
        var profile = new WeaselTsfState.InputProcessorProfile();
        var memory = profile.getPointer();
        memory.clear(profile.size());
        memory.setInt(0, 1);
        memory.setShort(4, (short) 0x0804);
        profile.read();
        assertFalse(profile.isWeasel());

        // TF_INPUTPROCESSORPROFILE places the CLSID after DWORD, LANGID and padding.
        var clsid = new GUID("A3F4CDED-B1E9-41EE-9CA6-7B4D0DE6CB0A");
        memory.write(8, clsid.getPointer().getByteArray(0, 16), 0, 16);
        profile.read();
        assertTrue(profile.isWeasel());

        memory.setInt(0, 2);
        profile.read();
        assertFalse(profile.isWeasel());
    }

    @Test
    public void fullWidthAndPunctuationFlagsDoNotChangeLanguage() {
        for (int flags : new int[]{0, 8, 1024, 1032}) {
            assertEquals(ImeState.ENGLISH, WeaselTsfState.conversionState(flags));
            assertEquals(ImeState.CHINESE, WeaselTsfState.conversionState(flags | 1));
        }
    }
}
