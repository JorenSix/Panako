package be.panako.tests;

import be.panako.strategy.olaf.OlafStrategy;
import be.panako.util.AudioFileUtils;
import be.panako.util.Config;
import be.panako.util.Key;
import be.tarsos.dsp.AudioEvent;
import be.tarsos.dsp.AudioProcessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AudioFileUtilsTest extends OlafStrategy {
    @TempDir Path temp;
    private final String probe = Config.get(Key.AUDIO_DURATION_COMMAND);
    private final String decoder = Config.get(Key.DECODER_PIPE_COMMAND);
    private final String step = Config.get(Key.MONITOR_STEP_SIZE);
    private final String overlap = Config.get(Key.MONITOR_OVERLAP);

    @AfterEach
    void restore() {
        Config.set(Key.AUDIO_DURATION_COMMAND, probe);
        Config.set(Key.DECODER_PIPE_COMMAND, decoder);
        Config.set(Key.MONITOR_STEP_SIZE, step);
        Config.set(Key.MONITOR_OVERLAP, overlap);
    }

    private File audio() throws IOException {
        File file = temp.resolve("a 'quoted' \"track\" $HOME %channels% = é.wav").toFile();
        byte[] pcm = new byte[3 * 8000 * 2];
        // The middle second has a constant positive signal.
        for (int i = 16001; i < 32000; i += 2) pcm[i] = 64;
        AudioFormat format = new AudioFormat(8000, 16, 1, true, false);
        try (AudioInputStream input = new AudioInputStream(new ByteArrayInputStream(pcm), format, 24000)) {
            AudioSystem.write(input, AudioFileFormat.Type.WAVE, file);
        }
        return file;
    }

    @Test
    void probeAndFallbackHandleLiteralPaths() throws IOException {
        File file = audio();
        Config.set(Key.DECODER_PIPE_COMMAND, "missing-decoder");
        assertEquals(3, AudioFileUtils.audioFileDurationInSeconds(file), 0.001);
        Config.set(Key.DECODER_PIPE_COMMAND, decoder);
        for (String command : List.of("missing-probe", "echo NaN", "echo -2", "echo N/A")) {
            Config.set(Key.AUDIO_DURATION_COMMAND, command);
            assertEquals(3, AudioFileUtils.audioFileDurationInSeconds(file), 0.001);
        }
    }

    @Test
    void seekAndResampleOnlyTheRequestedInterval() throws IOException {
        List<Float> samples = new ArrayList<>();
        AudioFileUtils.decode(audio().getPath(), 16000, 400, 0, 1.25, 0.5, new AudioProcessor() {
            public boolean process(AudioEvent event) {
                for (float sample : event.getFloatBuffer()) samples.add(sample);
                return true;
            }
            public void processingFinished() {}
        });
        assertEquals(8000, samples.size());
        assertEquals(0.5, samples.get(4000), 0.001);
    }

    @Test
    void invalidInputFailsInsteadOfReturningZeroDuration() throws IOException {
        File file = Files.writeString(temp.resolve("broken.wav"), "invalid").toFile();
        assertThrows(UncheckedIOException.class, () -> AudioFileUtils.audioFileDurationInSeconds(file));
    }

    @Test
    void monitoringIncludesExactEndAndRejectsNonAdvancingWindows() throws IOException {
        String path = audio().getPath();
        Config.set(Key.MONITOR_STEP_SIZE, "2");
        Config.set(Key.MONITOR_OVERLAP, "1");
        List<Integer> starts = new ArrayList<>();
        forEachWindow(path, (start, length) -> starts.add(start));
        assertEquals(List.of(0, 1), starts);
        for (String invalid : List.of("-1", "2", "3")) {
            Config.set(Key.MONITOR_OVERLAP, invalid);
            assertThrows(IllegalArgumentException.class, () -> forEachWindow(path, (s, n) -> fail()));
        }
    }

    @Test
    void oversizedProbeOutputFallsBackWithoutFillingThePipe() throws IOException {
        File file = audio();
        Path noise = Files.writeString(temp.resolve("output.txt"), "x".repeat(2_000_000));
        Config.set(Key.AUDIO_DURATION_COMMAND, "cat \"" + noise + "\"");
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertEquals(3, AudioFileUtils.audioFileDurationInSeconds(file), 0.001));
    }

    @Test
    void nonzeroExitInvalidatesPartialOutput() throws IOException {
        File file = audio();
        Config.set(Key.AUDIO_DURATION_COMMAND, "sh -c 'echo 42; exit 1'");
        assertEquals(3, AudioFileUtils.audioFileDurationInSeconds(file), 0.001);
        Config.set(Key.DECODER_PIPE_COMMAND, "sh -c 'printf abcd; exit 7'");
        UncheckedIOException error = assertThrows(UncheckedIOException.class,
                () -> AudioFileUtils.audioFileDurationInSeconds(file));
        assertTrue(error.getCause().getMessage().contains("status 7"));
    }

    @Test
    void processorFailureStopsTheDecoder() throws Exception {
        Path pid = temp.resolve("decoder.pid");
        Path script = Files.writeString(temp.resolve("decoder.sh"),
                "echo $$ > \"$1\"\nprintf '12345678'\nexec sleep 20\n");
        Config.set(Key.DECODER_PIPE_COMMAND, "sh \"" + script + "\" %resource%");
        IllegalStateException failure = new IllegalStateException("stop processing");
        AudioProcessor processor = new AudioProcessor() {
            public boolean process(AudioEvent event) { throw failure; }
            public void processingFinished() {}
        };
        assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                assertSame(failure, assertThrows(IllegalStateException.class, () ->
                        AudioFileUtils.decode(pid.toString(), 8000, 4, 0, 0, 0, processor))));
        var child = ProcessHandle.of(Long.parseLong(Files.readString(pid).trim()));
        if (child.isPresent()) child.get().onExit().get(5, TimeUnit.SECONDS);
    }
}
