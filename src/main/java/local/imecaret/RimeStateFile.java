package local.imecaret;

import com.intellij.openapi.util.SystemInfo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

final class RimeStateFile {
    static final String FILE_NAME = "ime-caret.state";
    private static final int MAX_RECORD_SIZE = 160;
    private static final Duration FOCUS_LEAD = Duration.ofMillis(350);
    private static final Pattern RECORD = Pattern.compile(
            "ascii=([01])(?: event=(focus|input|option) app=([a-z0-9_.-]{1,96}))?\n");

    private record Report(ImeState state, boolean focus, String client, Instant written) {}

    private final Path path;
    private final String client;
    private Report lastReport;
    private Instant usedFocus;
    private Instant usedActivation;

    RimeStateFile(Path path) {
        this(path, SystemInfo.isWindows ? currentExecutable() : null);
    }

    RimeStateFile(Path path, String client) {
        this.path = path;
        this.client = client;
    }

    private static String currentExecutable() {
        return ProcessHandle.current().info().command()
                .map(command -> Path.of(command).getFileName().toString().toLowerCase(Locale.ROOT))
                .orElse("");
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
        Report report = readReport();
        if (report == null || !Objects.equals(report.client, client)) {
            return ImeState.UNKNOWN;
        }
        if (report.written.isBefore(activated)) {
            // Weasel's TSF callback can run just before JetBrains sees the same activation.
            if (!report.focus || activated.isAfter(report.written.plus(FOCUS_LEAD))) {
                return ImeState.UNKNOWN;
            }
        }
        if (report.focus) {
            if (report.written.equals(usedFocus) && !activated.equals(usedActivation)) {
                return ImeState.UNKNOWN;
            }
            usedFocus = report.written;
            usedActivation = activated;
        }
        return report.state;
    }

    private Report readReport() {
        try {
            var before = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!before.isRegularFile() || before.size() > MAX_RECORD_SIZE) {
                lastReport = null;
                return null;
            }
            byte[] bytes;
            try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                bytes = input.readNBytes(MAX_RECORD_SIZE + 1);
            }
            var after = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (after.size() == bytes.length && before.lastModifiedTime().equals(after.lastModifiedTime())) {
                var match = RECORD.matcher(new String(bytes, StandardCharsets.US_ASCII));
                if (match.matches()) {
                    lastReport = new Report(match.group(1).equals("1") ? ImeState.ENGLISH : ImeState.CHINESE,
                            "focus".equals(match.group(2)), match.group(3), after.lastModifiedTime().toInstant());
                }
            }
        } catch (NoSuchFileException ignored) {
            lastReport = null;
        } catch (IOException ignored) {
            // Windows can hold the file open briefly while publishing the next record.
        }
        return lastReport;
    }
}
