package local.imecaret;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.Assert.assertEquals;

public class RimeStateFileTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void ignoresSamplesFromBeforeActivation() throws Exception {
        Path file = folder.getRoot().toPath().resolve("state");
        var state = new RimeStateFile(file);
        Instant now = Instant.now();
        write(file, "ascii=0\n", now.minusSeconds(10));
        assertEquals(ImeState.UNKNOWN, state.readSince(now));
        write(file, "ascii=1\n", now.plusSeconds(1));
        assertEquals(ImeState.ENGLISH, state.readSince(now));
        assertEquals(ImeState.UNKNOWN, state.readSince(now.plusSeconds(2)));
    }

    @Test
    public void retriesAnIncompleteWriteAtTheSameTimestamp() throws Exception {
        Path file = folder.getRoot().toPath().resolve("state");
        var state = new RimeStateFile(file);
        Instant now = Instant.now();
        write(file, "ascii=1\n", now.plusSeconds(1));
        assertEquals(ImeState.ENGLISH, state.readSince(now));
        write(file, "ascii=0", now.plusSeconds(2));
        assertEquals(ImeState.ENGLISH, state.readSince(now));
        write(file, "ascii=0\n", now.plusSeconds(2));
        assertEquals(ImeState.CHINESE, state.readSince(now));
        Files.delete(file);
        assertEquals(ImeState.UNKNOWN, state.readSince(now));
    }

    @Test
    public void rejectsInvalidRecords() {
        for (String invalid : new String[]{"", "ascii=0", "ascii=2\n", "ascii=1\njunk"}) {
            assertEquals(ImeState.UNKNOWN, RimeStateFile.decode(invalid.getBytes(StandardCharsets.US_ASCII)));
        }
    }

    private static void write(Path path, String content, Instant time) throws Exception {
        Files.writeString(path, content);
        Files.setLastModifiedTime(path, FileTime.from(time));
    }
}
