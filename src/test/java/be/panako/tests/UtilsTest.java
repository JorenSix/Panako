package be.panako.tests;

import be.panako.strategy.olaf.OlafFingerprint;
import be.panako.strategy.panako.PanakoFingerprint;
import be.panako.util.AudioFileUtils;
import be.panako.util.FileUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class UtilsTest {
    @Test
    void fingerprintHashesMatchTheOriginalJava11Build() {
        assertEquals(1350978888L, new OlafFingerprint(2, 50, 1, 6, 40, 4, 10, 60, 2).hash());
        assertEquals(1350585696L, new PanakoFingerprint(2, 50, 1, 6, 40, 4, 10, 60, 2).hash());
    }

    @Test
    @Tag("dataset")
    void originalMp3HashAndDuration() throws IOException {
        List<Path> files = TestData.files("queries");
        assertEquals(20, AudioFileUtils.audioFileDurationInSeconds(files.get(0).toFile()), 0.05);
        assertEquals(2035021894, FileUtils.getFileHash(files.get(0).toFile()));
        assertNotEquals(2035021894, FileUtils.getFileHash(files.get(1).toFile()));
    }

    @Test
    void identifiersUseNumericStemsOrSampledContent(@TempDir Path dir) throws IOException {
        byte[] content = new byte[150000];
        new Random(42).nextBytes(content);
        Path file = Files.write(dir.resolve("track.wav"), content);
        Path copy = Files.copy(file, dir.resolve("copy.mp3"));
        assertEquals(123, FileUtils.getIdentifier(dir.resolve("00123.wav").toString()));
        assertEquals(FileUtils.getIdentifier(file.toString()), FileUtils.getIdentifier(copy.toString()));
        content[75000]++;
        Files.write(copy, content);
        assertNotEquals(FileUtils.getIdentifier(file.toString()), FileUtils.getIdentifier(copy.toString()));
    }
}
