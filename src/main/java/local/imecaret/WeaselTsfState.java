package local.imecaret;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.COM.Unknown;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.Guid.IID;
import com.sun.jna.platform.win32.Guid.REFIID;
import com.sun.jna.platform.win32.OleAuto;
import com.sun.jna.platform.win32.Variant;
import com.sun.jna.platform.win32.Variant.VARIANT;
import com.sun.jna.platform.win32.WinDef.HKL;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

final class WeaselTsfState {
    private static final GUID WEASEL_CLSID = new GUID("A3F4CDED-B1E9-41EE-9CA6-7B4D0DE6CB0A");
    private static final String KEYBOARD_TIP = "34745C63-B2F0-4784-8B67-5E12C8701A31";
    private static final String CONVERSION_MODE = "CCF05DD8-4A87-11D7-A6E2-00065B84435C";
    private static final String PROFILE_MANAGER = "71C6E74C-0F28-11D8-A82A-00065B84435C";
    private static final String COMPARTMENT_MANAGER = "7DCF57AC-18AD-438B-824D-979BFFB74B7C";
    private static final int TF_PROFILETYPE_INPUTPROCESSOR = 1;
    private static final int TF_CONVERSIONMODE_NATIVE = 1;
    private static final int GET_ACTIVE_PROFILE = 10;
    private static final int GET_COMPARTMENT = 3;
    private static final int GET_VALUE = 4;

    public interface Msctf extends StdCallLibrary {
        int TF_GetThreadMgr(PointerByReference manager);
        int TF_CreateInputProcessorProfiles(PointerByReference profiles);
    }

    @Structure.FieldOrder({"type", "language", "clsid", "profile", "category",
            "substituteLayout", "capabilities", "layout", "flags"})
    public static class InputProcessorProfile extends Structure {
        public int type;
        public short language;
        public GUID clsid = new GUID();
        public GUID profile = new GUID();
        public GUID category = new GUID();
        public HKL substituteLayout;
        public int capabilities;
        public HKL layout;
        public int flags;

        boolean isWeasel() {
            return type == TF_PROFILETYPE_INPUTPROCESSOR && WEASEL_CLSID.equals(clsid);
        }
    }

    private final Msctf tsf = Native.load("msctf", Msctf.class);
    private final GUID keyboardTip = new GUID(KEYBOARD_TIP);
    private final GUID conversionMode = new GUID(CONVERSION_MODE);
    private final REFIID profileManager = new REFIID(new IID(PROFILE_MANAGER));
    private final REFIID compartmentManager = new REFIID(new IID(COMPARTMENT_MANAGER));

    static ImeState conversionState(int flags) {
        return (flags & TF_CONVERSIONMODE_NATIVE) != 0 ? ImeState.CHINESE : ImeState.ENGLISH;
    }

    // Called on the Windows thread that owns the foreground IDEA window.
    ImeState read() {
        var thread = new PointerByReference();
        if (tsf.TF_GetThreadMgr(thread) != 0 || thread.getValue() == null) {
            return ImeState.UNKNOWN;
        }
        try (var manager = new ComObject(thread.getValue());
             var compartments = manager.query(compartmentManager)) {
            if (compartments == null || !isWeaselActive()) {
                return ImeState.UNKNOWN;
            }
            var result = new PointerByReference();
            if (compartments.call(GET_COMPARTMENT, conversionMode, result) != 0 || result.getValue() == null) {
                return ImeState.UNKNOWN;
            }
            try (var mode = new ComObject(result.getValue())) {
                var value = new VARIANT();
                try {
                    if (mode.call(GET_VALUE, value) != 0 || value.getVarType().intValue() != Variant.VT_I4) {
                        return ImeState.UNKNOWN;
                    }
                    return conversionState(value.intValue());
                } finally {
                    OleAuto.INSTANCE.VariantClear(value);
                }
            }
        }
    }

    private boolean isWeaselActive() {
        var profiles = new PointerByReference();
        if (tsf.TF_CreateInputProcessorProfiles(profiles) != 0 || profiles.getValue() == null) {
            return false;
        }
        try (var inputProfiles = new ComObject(profiles.getValue());
             var manager = inputProfiles.query(profileManager)) {
            if (manager == null) {
                return false;
            }
            var active = new InputProcessorProfile();
            return manager.call(GET_ACTIVE_PROFILE, keyboardTip, active) == 0 && active.isWeasel();
        }
    }

    private static final class ComObject extends Unknown implements AutoCloseable {
        ComObject(Pointer pointer) {
            super(pointer);
        }

        ComObject query(REFIID iid) {
            var ref = new PointerByReference();
            return QueryInterface(iid, ref).intValue() == 0 && ref.getValue() != null
                    ? new ComObject(ref.getValue()) : null;
        }

        int call(int slot, Object... parameters) {
            Object[] arguments = new Object[parameters.length + 1];
            arguments[0] = getPointer();
            System.arraycopy(parameters, 0, arguments, 1, parameters.length);
            return _invokeNativeInt(slot, arguments);
        }

        @Override
        public void close() {
            Release();
        }
    }
}
