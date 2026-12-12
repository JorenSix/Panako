package be.panako.util;

import be.tarsos.dsp.AudioDispatcher;
import be.tarsos.dsp.AudioProcessor;
import be.tarsos.dsp.io.jvm.JVMAudioInputStream;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decode audio and probe duration without passing resource names through a shell. */
public final class AudioFileUtils {
    private static final Logger LOG = Logger.getLogger(AudioFileUtils.class.getName());
    private static final Pattern ARGUMENT = Pattern.compile("\"([^\"]*)\"|'([^']*)'|\\S+");

    private AudioFileUtils() {}

    // Split the configured template first. A resource always stays in one argument,
    // including when it contains quotes, spaces or another placeholder.
    private static List<String> command(Key key, String resource, int rate, double start, double length) {
        List<String> args = new ArrayList<>();
        Matcher matcher = ARGUMENT.matcher(Config.get(key));
        while (matcher.find()) {
            String arg = matcher.group(1) != null ? matcher.group(1)
                    : matcher.group(2) != null ? matcher.group(2) : matcher.group();
            if (arg.equals("%number_of_seconds%")) {
                if (length > 0) {
                    args.add("-t");
                    args.add(Double.toString(length));
                }
            } else {
                args.add(arg.replace("%sample_rate%", Integer.toString(rate))
                        .replace("%channels%", "1")
                        .replace("%input_seeking%", Double.toString(start))
                        .replace("%resource%", resource));
            }
        }
        if (args.isEmpty()) throw new IllegalArgumentException("Empty command for " + key);
        return args;
    }

    /**
     * Decode signed 16-bit mono PCM.
     * @param resource file or stream
     * @param rate samples per second
     * @param size samples per block
     * @param overlap shared samples
     * @param start offset in seconds
     * @param length seconds, or zero to read to EOF
     * @param processor receives decoded blocks
     */
    public static void decode(String resource, int rate, int size, int overlap, double start,
                              double length, AudioProcessor processor) {
        decodePcm(resource, rate, start, length, input -> {
            AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
            AudioInputStream pcm = new AudioInputStream(input, format, AudioSystem.NOT_SPECIFIED);
            AudioDispatcher dispatcher = new AudioDispatcher(new JVMAudioInputStream(pcm), size, overlap);
            dispatcher.addAudioProcessor(processor);
            dispatcher.run();
            return 0L;
        });
    }

    private interface PcmReader {
        long read(InputStream input) throws IOException;
    }

    private static long decodePcm(String resource, int rate, double start, double length, PcmReader reader) {
        List<String> args = command(Key.DECODER_PIPE_COMMAND, resource, rate, start, length);
        try {
            Process process = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try (InputStream input = new BufferedInputStream(process.getInputStream(),
                    Config.getInt(Key.DECODER_PIPE_BUFFER_SIZE))) {
                process.getOutputStream().close();
                long count = reader.read(input);
                int status = process.waitFor();
                if (status != 0) {
                    throw new IOException(args.get(0) + " exited with status " + status);
                }
                return count;
            } finally {
                process.destroyForcibly();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not decode " + resource, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted decoding " + resource, e);
        }
    }

    /**
     * Probe the file, falling back to counting decoded PCM samples.
     * @param audioFile file to measure
     * @return duration in seconds
     */
    public static float audioFileDurationInSeconds(File audioFile) {
        String path = audioFile.getAbsolutePath();
        List<String> args = command(Key.AUDIO_DURATION_COMMAND, path, 0, 0, 0);
        try {
            Process probe = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                probe.getOutputStream().close();
                // Drain stdout while the probe runs. One duration needs only a few bytes.
                FutureTask<Float> duration = new FutureTask<>(() -> {
                    try (InputStream output = probe.getInputStream()) {
                        byte[] bytes = output.readNBytes(129);
                        if (bytes.length > 128 || probe.waitFor() != 0) return Float.NaN;
                        return Float.parseFloat(new String(bytes, StandardCharsets.UTF_8));
                    }
                });
                Thread reader = new Thread(duration, "panako-duration");
                reader.setDaemon(true);
                reader.start();
                float seconds = duration.get(15, TimeUnit.SECONDS);
                if (Float.isFinite(seconds) && seconds >= 0) return seconds;
            } finally {
                probe.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted probing " + path, e);
        } catch (IOException | ExecutionException | TimeoutException e) {
            LOG.fine(e.toString());
        }
        LOG.warning("Duration probe failed, decoding " + path);
        int rate = 8000;
        long bytes = decodePcm(path, rate, 0, 0, input -> input.transferTo(OutputStream.nullOutputStream()));
        return bytes / (2f * rate);
    }
}
