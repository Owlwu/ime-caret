package local.imecaret;

import com.intellij.openapi.util.SystemInfo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;

final class RimeStateFile {
    static final String FILE_NAME = "ime-caret.state";
    private static final byte[] CHINESE = "ascii=0\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ENGLISH = "ascii=1\n".getBytes(StandardCharsets.US_ASCII);

    private final Path path;
    private FileTime lastModified;
    private ImeState lastState = ImeState.UNKNOWN;

    RimeStateFile(Path path) {
        this.path = path;
    }

    static Path defaultPath() {
        String override = System.getProperty("ime.caret.rime.dir");
        if (override != null && !override.isBlank()) {
            return Path.of(override, FILE_NAME);
        }
        if (SystemInfo.isWindows) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return Path.of(appData, "Rime", FILE_NAME);
            }
        } else if (SystemInfo.isMac) {
            return Path.of(System.getProperty("user.home"), "Library", "Rime", FILE_NAME);
        }
        return null;
    }

    ImeState readSince(Instant activated) {
        if (path == null || activated == null) {
            return ImeState.UNKNOWN;
        }
        try {
            FileTime modified = Files.getLastModifiedTime(path);
            if (modified.toInstant().isBefore(activated)) {
                return ImeState.UNKNOWN;
            }
            if (modified.equals(lastModified)) {
                return lastState;
            }
            byte[] record;
            try (var input = Files.newInputStream(path)) {
                record = input.readNBytes(ENGLISH.length + 1);
            }
            ImeState state = decode(record);
            // Keep the last valid sample during an incomplete write. Retry on the next poll.
            if (state == ImeState.UNKNOWN || !modified.equals(Files.getLastModifiedTime(path))) {
                return lastModified != null && !lastModified.toInstant().isBefore(activated)
                        ? lastState : ImeState.UNKNOWN;
            }
            lastModified = modified;
            lastState = state;
            return state;
        } catch (IOException ignored) {
            // The file may be absent, or briefly locked by the writer on Windows.
            lastModified = null;
            lastState = ImeState.UNKNOWN;
            return ImeState.UNKNOWN;
        }
    }

    static ImeState decode(byte[] record) {
        if (Arrays.equals(record, ENGLISH)) {
            return ImeState.ENGLISH;
        }
        if (Arrays.equals(record, CHINESE)) {
            return ImeState.CHINESE;
        }
        return ImeState.UNKNOWN;
    }
}
