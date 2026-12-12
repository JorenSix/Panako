package be.panako.tests;

import be.panako.strategy.panako.PanakoFingerprint;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.zip.InflaterInputStream;

import static org.junit.jupiter.api.Assertions.*;

class PackagedCliTest {
    @TempDir Path home;

    private String run(String... args) throws Exception {
        return runExpecting(true, args);
    }

    private String runExpecting(boolean success, String... args) throws Exception {
        Path out = home.resolve("stdout");
        Path err = home.resolve("stderr");
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + home, "-Dpanako.config=" + home.resolve("config.properties"),
                "-jar", System.getProperty("panako.jar")));
        command.addAll(List.of(args));
        Process child = new ProcessBuilder(command).directory(home.toFile())
                .redirectOutput(out.toFile()).redirectError(err.toFile()).start();
        try {
            assertTrue(child.waitFor(60, TimeUnit.SECONDS), command.toString());
            String errors = Files.readString(err);
            if (success) {
                assertEquals(0, child.exitValue(), errors);
            } else {
                assertNotEquals(0, child.exitValue(), command.toString());
                assertTrue(errors.contains("Could not decode"), errors);
                assertTrue(errors.contains("404.wav"), errors);
            }
            return Files.readString(out).trim();
        } finally {
            child.destroyForcibly();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLAF", "PANAKO"})
    void statsReportsActualDatabaseSize(String name) throws Exception {
        String strategy = "STRATEGY=" + name;
        String stats = run(strategy, "stats");
        Path data = home.resolve(".panako/dbs/" + name.toLowerCase(java.util.Locale.ROOT) + "_db/data.mdb");
        long bytes = Files.size(data);
        assertTrue(bytes > 0);
        assertTrue(stats.contains("(" + bytes + " bytes)"), stats);

        Path custom = home.resolve("custom index");
        String folder = name + "_LMDB_FOLDER=" + custom;
        String ref = wave("314.wav", new byte[96000], 0, 96000);
        run(strategy, folder, "store", ref);
        stats = run(strategy, folder, "stats");
        assertTrue(stats.contains("(" + Files.size(custom.resolve("data.mdb")) + " bytes)"), stats);
    }

    @Test
    void versionHelpAndOverrides() throws Exception {
        assertTrue(run("--version").contains("Version: "));
        assertTrue(run("--help").contains("Usage: panako"));
        assertTrue(run("q", "--help").contains("panako query audio_file..."));
        assertTrue(run("mon").contains("panako monitor audio_file..."));
        assertTrue(run("sto", "-h").contains("panako store [audiofilelist.txt"));
        assertTrue(run("print", "--help").contains("-ep"));
        assertTrue(run("toJson", "--help").contains("--base64"));
        String assignment = "AUDIO_DURATION_COMMAND=ffprobe -show_entries format=duration";
        assertTrue(run(assignment).contains(assignment));
        assertFalse(run("config").lines().anyMatch(assignment::equals));
    }

    private String wave(String name, byte[] pcm, int offset, int length) throws IOException {
        Path path = home.resolve(name);
        AudioFormat format = new AudioFormat(16000, 16, 1, true, false);
        try (AudioInputStream input = new AudioInputStream(
                new ByteArrayInputStream(pcm, offset, length), format, length / 2)) {
            AudioSystem.write(input, AudioFileFormat.Type.WAVE, path.toFile());
        }
        return path.toString();
    }

    private String[] query(String strategy, String path) throws Exception {
        String output = run(strategy, "query", path);
        String[] lines = output.split("\\R");
        assertEquals(2, lines.length, output);
        assertEquals(13, lines[0].split(";").length);
        String[] fields = lines[1].split("\\s*;\\s*");
        assertEquals(13, fields.length, output);
        assertEquals(path, fields[2]);
        return fields;
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLAF", "PANAKO"})
    void jsonExportRoundTripsWithoutStorage(String name) throws Exception {
        String strategy = "STRATEGY=" + name;
        byte[] pcm = new byte[8 * 32000];
        new Random(1357).nextBytes(pcm);
        String input = wave("曲 \"quote\" \\ tab\tline\n314.wav", pcm, 0, pcm.length);
        String silence = wave("silent.wav", new byte[96000], 0, 96000);
        JsonObject single = JsonParser.parseString(run(strategy, "toJson", input)).getAsJsonObject();
        assertEquals(input, single.get("path").getAsString());
        if (name.equals("PANAKO")) assertPanakoHashes(single);
        JsonObject fp = single.getAsJsonArray("fingerprints").get(0).getAsJsonObject();
        for (String key : List.of("t1", "f1", "m1", "t2", "f2", "m2", "t3", "f3", "m3", "hash")) {
            assertTrue(fp.get(key).getAsJsonPrimitive().isNumber(), key);
        }
        assertTrue(fp.get("t3").getAsInt() > fp.get("t1").getAsInt());
        if (name.equals("OLAF")) {
            JsonObject point = single.getAsJsonArray("eventPoints").get(0).getAsJsonObject();
            assertTrue(point.get("frequencyHz").getAsDouble() > 0);
            assertTrue(point.get("timeSeconds").getAsDouble() >= 0);
        }

        String json = run(strategy, "toJson", input, silence);
        var batch = JsonParser.parseString(json).getAsJsonArray();
        assertEquals(2, batch.size());
        assertEquals(input, batch.get(0).getAsJsonObject().get("path").getAsString());
        if (name.equals("OLAF")) assertEquals(single, batch.get(0));
        else assertPanakoHashes(batch.get(0).getAsJsonObject());
        assertEquals(silence, batch.get(1).getAsJsonObject().get("path").getAsString());
        assertEquals(0, batch.get(1).getAsJsonObject().getAsJsonArray("fingerprints").size());
        String flag = name.equals("OLAF") ? "--base64" : "-b64";
        byte[] compressed = Base64.getDecoder().decode(run(strategy, "toJson", flag, input, silence));
        try (var stream = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            String decoded = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            var records = JsonParser.parseString(decoded).getAsJsonArray();
            assertEquals(2, records.size());
            assertEquals(input, records.get(0).getAsJsonObject().get("path").getAsString());
            assertEquals(batch.get(1), records.get(1));
            if (name.equals("OLAF")) assertEquals(json, decoded);
            else assertPanakoHashes(records.get(0).getAsJsonObject());
        }
        assertFalse(Files.exists(home.resolve(".panako/dbs")));
    }

    // Independent Panako extractions can differ on Linux. Verify each hash from its own points.
    private static void assertPanakoHashes(JsonObject record) {
        var fingerprints = record.getAsJsonArray("fingerprints");
        assertTrue(fingerprints.size() > 0);
        for (var element : fingerprints) {
            JsonObject fp = element.getAsJsonObject();
            PanakoFingerprint fingerprint = new PanakoFingerprint(
                    fp.get("t1").getAsInt(), fp.get("f1").getAsInt(), fp.get("m1").getAsFloat(),
                    fp.get("t2").getAsInt(), fp.get("f2").getAsInt(), fp.get("m2").getAsFloat(),
                    fp.get("t3").getAsInt(), fp.get("f3").getAsInt(), fp.get("m3").getAsFloat());
            assertEquals(fingerprint.hash(), fp.get("hash").getAsLong());
        }
    }

    @Test
    void wholeFileWithRepeatedHashesMatchesAcrossItsDuration() throws Exception {
        // At 16 kHz, start with 12.288 s of noise and repeat a 4.096 s block 24 times.
        int block = 65536 * 2;
        byte[] pcm = new byte[27 * block];
        new Random(1357).nextBytes(pcm);
        for (int i = 4; i < 27; i++) {
            System.arraycopy(pcm, 3 * block, pcm, i * block, block);
        }
        String ref = wave("777.wav", pcm, 0, pcm.length);
        String excerpt = wave("excerpt.wav", pcm, 0, 12 * 32000);
        String strategy = "STRATEGY=PANAKO";
        run(strategy, "PANAKO_CACHE_TO_FILE=FALSE", "store", ref);
        assertEquals("777", query(strategy, excerpt)[6]);
        String[] result = query(strategy, ref);
        assertEquals("777", result[6]);
        assertTrue(Double.parseDouble(result[4]) - Double.parseDouble(result[3]) > 100);
        assertTrue(Double.parseDouble(result[12]) > 0.9);
    }

    @Test
    void sameUsesMemoryEvenWithPanakoConfigured() throws Exception {
        byte[] pcm = new byte[10 * 32000];
        new Random(1357).nextBytes(pcm);
        String ref = wave("314.wav", pcm, 0, pcm.length);
        String output = run("STRATEGY=PANAKO", "same", ref, ref);
        assertTrue(output.matches("Percentage of seconds with fingerprint matches: [1-9][0-9]*%"), output);
        assertFalse(Files.exists(home.resolve(".panako/dbs")));
    }

    @Test
    void deduplicationExcludesNestedInputAndGroupsIdenticalCopies() throws Exception {
        Files.createDirectory(home.resolve("nested"));
        byte[] pcm = new byte[20 * 32000];
        new Random(1357).nextBytes(pcm);
        String original = wave("nested/original.wav", pcm, 0, pcm.length);
        String copy = Files.copy(Path.of(original), home.resolve("copy.wav")).toString();

        String groups = run("deduplication", "--file_hash", original, copy);
        assertTrue(groups.endsWith(";" + original + ";" + copy), groups);
        assertEquals(run("resolve", original), run("resolve", copy));

        String result = run("MONITOR_STEP_SIZE=12", "OLAF_CACHE_TO_FILE=FALSE",
                "OLAF_USE_CACHED_PRINTS=FALSE", "deduplication", original);
        assertEquals(2, result.lines().filter(line -> line.contains(" ; null ; null ; ")).count(), result);
    }

    @Test
    void silentInputHasNoSpectrum() throws Exception {
        String silence = wave("314.wav", new byte[96000], 0, 96000);
        for (String strategy : List.of("OLAF", "PANAKO")) {
            assertEquals("", run("STRATEGY=" + strategy, "print", "-sv", silence));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLAF", "PANAKO"})
    void storeQueryAndDeleteAcrossProcesses(String name) throws Exception {
        String strategy = "STRATEGY=" + name;
        byte[] pcm = new byte[20 * 32000];
        new Random(1357).nextBytes(pcm);
        String ref = wave("314.wav", pcm, 0, pcm.length);
        String excerpt = wave("excerpt with spaces.wav", pcm, 131072, 12 * 32000);
        String stored = run(strategy, "store", ref);
        assertEquals(6, stored.split("\\R")[1].split(";").length);
        assertEquals("314", run(strategy, "resolve", ref));
        assertTrue(run(strategy, "metadata", ref).startsWith("314 ; "));
        assertTrue(run(strategy, "store", ref).contains("already stored"));
        String[] match = query(strategy, excerpt);
        assertEquals("314", match[6]);
        assertEquals(4.096, Double.parseDouble(match[7]) - Double.parseDouble(match[3]), 0.1);
        assertTrue(Double.parseDouble(match[9]) > 0);
        Path cache = home.resolve(".panako/dbs/" + name.toLowerCase(java.util.Locale.ROOT) + "_cache");
        assertTrue(Files.exists(cache.resolve("314.tdb")));
        var exported = JsonParser.parseString(run(strategy, "toJson", ref)).getAsJsonObject();
        assertEquals(ref, exported.get("path").getAsString());
        var prints = exported.getAsJsonArray("fingerprints");
        if (name.equals("PANAKO")) {
            assertPanakoHashes(exported);
        } else {
            List<String> storedPrints = Files.readAllLines(cache.resolve("314.tdb"));
            assertEquals(storedPrints.size(), prints.size());
            for (int i = 0; i < storedPrints.size(); i++) {
                String[] fields = storedPrints.get(i).split(" ");
                JsonObject print = prints.get(i).getAsJsonObject();
                assertTrue(print.get("t3").getAsInt() > print.get("t1").getAsInt());
                assertEquals(Long.parseLong(fields[0]), print.get("hash").getAsLong());
                assertEquals(Integer.parseInt(fields[2]), print.get("t1").getAsInt());
            }
        }
        String windows = run(strategy, "MONITOR_STEP_SIZE=12", "monitor", excerpt);
        assertEquals(2, windows.split("\\R").length, windows);
        assertTrue(windows.contains(" ; 314 ; "), windows);
        assertFalse(run(strategy, "delete", ref).contains("skipped"));
        assertFalse(Files.exists(cache.resolve("314.tdb")));
        assertFalse(Files.exists(cache.resolve("314_meta_data.txt")));
        assertEquals("null", query(strategy, excerpt)[6]);
        assertTrue(run(strategy, "delete", ref).contains("skipped"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLAF", "PANAKO"})
    void clearPreservesUnrelatedFilesAndAllowsReindexing(String name) throws Exception {
        String strategy = "STRATEGY=" + name;
        byte[] pcm = new byte[20 * 32000];
        new Random(1357).nextBytes(pcm);
        String ref = wave("314.wav", pcm, 0, pcm.length);
        String excerpt = wave("excerpt.wav", pcm, 131072, 12 * 32000);
        run(strategy, "store", ref);
        assertEquals("314", query(strategy, excerpt)[6]);
        String prefix = ".panako/dbs/" + name.toLowerCase(java.util.Locale.ROOT);
        Path cache = home.resolve(prefix + "_cache");
        Path note = Files.createFile(home.resolve(prefix + "_db/notes.txt"));
        Path other = Files.createFile(cache.resolve("other.tdb"));
        run(strategy, "clear");
        assertAll(
                () -> assertTrue(Files.exists(note)),
                () -> assertTrue(Files.exists(other)),
                () -> assertFalse(Files.exists(cache.resolve("314.tdb"))),
                () -> assertFalse(Files.exists(cache.resolve("314_meta_data.txt"))),
                () -> assertEquals("null", query(strategy, excerpt)[6]),
                () -> assertFalse(run(strategy, "store", ref).contains("already stored")));
        assertEquals("314", query(strategy, excerpt)[6]);
    }

    @ParameterizedTest
    @ValueSource(strings = {"store", "query", "monitor", "delete"})
    void workerDecodeFailureReachesCli(String command) throws Exception {
        Path broken = home.resolve("404.wav");
        if (command.equals("delete")) {
            byte[] pcm = new byte[10 * 32000];
            new Random(1357).nextBytes(pcm);
            run("OLAF_CACHE_TO_FILE=FALSE", "store", wave("404.wav", pcm, 0, pcm.length));
        }
        Files.writeString(broken, "invalid audio");
        runExpecting(false, "AVAILABLE_PROCESSORS=2", "OLAF_USE_CACHED_PRINTS=FALSE",
                command, broken.toString());
    }

    @Test
    void mixedBatchFinishesValidFilesAndReportsFailure() throws Exception {
        String bad = Files.writeString(home.resolve("404.wav"), "invalid audio").toString();
        String good = wave("314.wav", new byte[96000], 0, 96000);
        String output = runExpecting(false, "AVAILABLE_PROCESSORS=2", "store", bad, good);
        assertTrue(output.contains("2; 2; 314.wav"), output);
    }
}
