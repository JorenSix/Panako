package be.panako.tests;

import be.panako.strategy.QueryResult;
import be.panako.strategy.QueryResultHandler;
import be.panako.strategy.Strategy;
import be.panako.strategy.olaf.OlafStrategy;
import be.panako.strategy.olaf.storage.OlafStorageKV;
import be.panako.strategy.panako.PanakoStrategy;
import be.panako.strategy.panako.storage.PanakoStorageKV;
import be.panako.util.Config;
import be.panako.util.Key;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Tag("dataset")
class DatasetTest {
    @TempDir Path temp;
    private final Map<Key, String> original = new EnumMap<>(Key.class);

    private void set(Key key, String value) {
        original.put(key, Config.get(key));
        Config.set(key, value);
    }

    @AfterEach
    void restore() {
        original.forEach(Config::set);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLAF", "OLAF_OTA", "PANAKO"})
    void recognizeExcerpts(String mode) throws IOException {
        boolean ota = mode.equals("OLAF_OTA");
        boolean panako = mode.equals("PANAKO");
        if (ota) {
            set(Key.OLAF_EPS_PER_FP, "2");
            set(Key.OLAF_MATCH_FALLBACK_TO_HIST, "TRUE");
            set(Key.OLAF_MIN_SEC_WITH_MATCH, "0.30");
        }
        set(panako ? Key.PANAKO_LMDB_FOLDER : Key.OLAF_LMDB_FOLDER, temp.toString());
        set(panako ? Key.PANAKO_CACHE_TO_FILE : Key.OLAF_CACHE_TO_FILE, "FALSE");
        set(panako ? Key.PANAKO_USE_CACHED_PRINTS : Key.OLAF_USE_CACHED_PRINTS, "FALSE");
        List<Path> references = TestData.files("reference");
        List<Path> queries = TestData.files(ota ? "queries_ota" : "queries");
        assertEquals(10, references.size());
        assertEquals(25, queries.size());
        Strategy strategy = panako ? new PanakoStrategy() : new OlafStrategy();
        try {
            Set<String> ids = new HashSet<>();
            for (Path ref : references) {
                String name = ref.getFileName().toString();
                ids.add(name.replace(".mp3", ""));
                assertTrue(strategy.store(ref.toString(), name) > 0, name);
            }
            if (panako) {
                for (Path ref : references) {
                    QueryResult result = query(strategy, ref);
                    assertEquals(ref.getFileName().toString().replace(".mp3", ""), result.refIdentifier);
                    assertTrue(result.percentOfSecondsWithMatches > 0 && result.percentOfSecondsWithMatches <= 1,
                            ref + " coverage " + result.percentOfSecondsWithMatches);
                }
            }
            assertAll(mode, queries.stream().map(path -> (Executable) () -> check(strategy, path, ids)));
        } finally {
            if (panako) PanakoStorageKV.getInstance().close();
            else OlafStorageKV.getInstance().close();
        }
    }

    private static QueryResult query(Strategy strategy, Path path) {
        String name = path.getFileName().toString();
        List<QueryResult> results = new ArrayList<>();
        strategy.query(path.toString(), 1, Set.of(), new QueryResultHandler() {
            public void handleQueryResult(QueryResult result) {
                assertNotNull(result.refIdentifier, name);
                results.add(result);
            }
            public void handleEmptyResult(QueryResult result) {
                assertNull(result.refIdentifier, name);
                results.add(result);
            }
        });
        assertEquals(1, results.size(), name);
        return results.get(0);
    }

    private static void check(Strategy strategy, Path path, Set<String> ids) {
        String name = path.getFileName().toString();
        String id = name.split("_")[0];
        int start = Integer.parseInt(name.split("_")[1].split("s")[0]);
        QueryResult result = query(strategy, path);
        // Repeated electronic loops in 1071559 make the offset ambiguous.
        boolean repeated = id.equals("1071559");
        if (!ids.contains(id) || (repeated && strategy instanceof OlafStrategy && result.refIdentifier == null)) {
            assertNull(result.refIdentifier, name);
            return;
        }
        assertEquals(id, result.refIdentifier, name);
        assertTrue(result.score > 0 && result.refStop > result.refStart, name);
        if (!repeated || strategy instanceof PanakoStrategy) assertEquals(start, result.refStart, 3.5, name);
    }
}
