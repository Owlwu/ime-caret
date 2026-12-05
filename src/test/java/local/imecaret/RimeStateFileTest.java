package local.imecaret;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.Assert.assertEquals;

public class RimeStateFileTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private Path file() {
        return folder.getRoot().toPath().resolve("state");
    }

    @Test
    public void ignoresOldUnscopedReportsOnMac() throws Exception {
        Path file = file();
        var reader = new RimeStateFile(file, null);
        Instant now = Instant.now();
        write(file, "ascii=0\n", now.minusSeconds(10));
        assertEquals(ImeState.UNKNOWN, reader.readSince(now));
        write(file, "ascii=1\n", now.plusSeconds(1));
        assertEquals(ImeState.ENGLISH, reader.readSince(now));
        assertEquals(ImeState.UNKNOWN, reader.readSince(now.plusSeconds(2)));
    }

    @Test
    public void readsAnEarlyWeaselFocusReportOnlyForTheMatchingClient() throws Exception {
        Path file = file();
        var reader = new RimeStateFile(file, "idea64.exe");
        Instant activation = Instant.now();
        write(file, "ascii=0\n", activation.plusMillis(1));
        assertEquals(ImeState.UNKNOWN, reader.readSince(activation));
        write(file, mode(0, "focus", "notepad.exe"), activation.minusMillis(150));
        assertEquals(ImeState.UNKNOWN, reader.readSince(activation));
        write(file, mode(1, "input", "idea64.exe"), activation.minusMillis(100));
        assertEquals(ImeState.UNKNOWN, reader.readSince(activation));
        write(file, mode(0, "focus", "idea64.exe"), activation.minusMillis(351));
        assertEquals(ImeState.UNKNOWN, reader.readSince(activation));
        write(file, mode(1, "focus", "idea64.exe"), activation.minusMillis(80));
        assertEquals(ImeState.ENGLISH, reader.readSince(activation));
        assertEquals(ImeState.ENGLISH, reader.readSince(activation));
        assertEquals(ImeState.UNKNOWN, reader.readSince(activation.plusMillis(100)));
    }

    @Test
    public void switchesBetweenTwoDifferentModesWithoutKeystrokes() throws Exception {
        Path file = file();
        var reader = new RimeStateFile(file, "idea64.exe");
        Instant activation = Instant.now();
        write(file, mode(0, "focus", "idea64.exe"), activation.plusMillis(1));
        assertEquals(ImeState.CHINESE, reader.readSince(activation));

        var nextActivation = activation.plusMillis(200);
        write(file, mode(1, "focus", "notepad.exe"), nextActivation.minusMillis(100));
        assertEquals(ImeState.UNKNOWN, reader.readSince(nextActivation));
        write(file, mode(1, "focus", "idea64.exe"), nextActivation.minusMillis(10));
        assertEquals(ImeState.ENGLISH, reader.readSince(nextActivation));
    }

    @Test
    public void retriesAnIncompleteWriteAndObservesSameTimestampChanges() throws Exception {
        Path file = file();
        var reader = new RimeStateFile(file, null);
        Instant now = Instant.now();
        Instant timestamp = now.plusSeconds(1);
        write(file, "ascii=1\n", timestamp);
        assertEquals(ImeState.ENGLISH, reader.readSince(now));
        write(file, "ascii=0", timestamp);
        assertEquals(ImeState.ENGLISH, reader.readSince(now));
        write(file, "ascii=0\n", timestamp);
        assertEquals(ImeState.CHINESE, reader.readSince(now));
        Files.delete(file);
        assertEquals(ImeState.UNKNOWN, reader.readSince(now));
    }

    @Test
    public void rejectsInvalidRecords() throws Exception {
        Path file = file();
        var reader = new RimeStateFile(file, null);
        Instant now = Instant.now();
        for (String invalid : new String[]{"", "ascii=0", "ascii=2\n", "ascii=1\njunk", "ascii=0 event=focus\n"}) {
            write(file, invalid, now.plusSeconds(1));
            assertEquals(ImeState.UNKNOWN, reader.readSince(now));
        }
    }

    private static String mode(int ascii, String event, String client) {
        return "ascii=" + ascii + " event=" + event + " app=" + client + "\n";
    }

    private static void write(Path path, String content, Instant time) throws Exception {
        Files.writeString(path, content);
        Files.setLastModifiedTime(path, FileTime.from(time));
    }
}
