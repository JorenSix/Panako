package be.panako.tests;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/** Original reference, query and over-the-air recordings. Only used with -Pdataset. */
final class TestData {
    private static final URI BASE = URI.create("https://0110.be/releases/Panako/Panako-test-dataset/");
    private static final Path CACHE = Path.of(System.getProperty("panako.dataset"));

    static List<Path> files(String folder) throws IOException {
        List<Path> files = new ArrayList<>();
        try (BufferedReader manifest = new BufferedReader(new InputStreamReader(
                TestData.class.getResourceAsStream("/dataset.sha256"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = manifest.readLine()) != null) {
                String[] entry = line.split("  ");
                if (entry[1].startsWith(folder + "/")) {
                    files.add(fetch(entry[1], entry[0]));
                }
            }
        }
        return files;
    }

    private static Path fetch(String name, String expected) throws IOException {
        Path file = CACHE.resolve(name);
        if (Files.isRegularFile(file) && expected.equals(sha256(file))) return file;
        if (Boolean.getBoolean("panako.offline")) {
            throw new IOException("Missing or corrupt offline fixture " + file);
        }
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), "audio", ".part");
        try {
            URLConnection connection = BASE.resolve(name).toURL().openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            try (InputStream input = connection.getInputStream()) {
                Files.copy(input, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!expected.equals(sha256(tmp))) throw new IOException("SHA-256 mismatch for " + name);
            return Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static String sha256(Path file) throws IOException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
            return String.format("%064x", new BigInteger(1, digest));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
