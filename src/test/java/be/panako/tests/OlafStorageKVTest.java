package be.panako.tests;

import be.panako.strategy.olaf.storage.OlafHit;
import be.panako.strategy.olaf.storage.OlafStorageKV;
import be.panako.util.Config;
import be.panako.util.Key;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class OlafStorageKVTest {
    private final String folder = Config.get(Key.OLAF_LMDB_FOLDER);
    private OlafStorageKV db;

    @BeforeEach
    void open(@TempDir Path temp) {
        Config.set(Key.OLAF_LMDB_FOLDER, temp.toString());
        db = new OlafStorageKV();
    }

    @AfterEach
    void close() {
        db.close();
        Config.set(Key.OLAF_LMDB_FOLDER, folder);
    }

    @Test
    void metadataRoundTrip() {
        assertNull(db.getMetadata(10));
        db.storeMetadata(10, "café/曲.mp3", 100.5f, 2000);
        var metadata = db.getMetadata(10);
        assertEquals("café/曲.mp3", metadata.path);
        assertEquals(100.5f, metadata.duration);
        assertEquals(2000, metadata.numFingerprints);
        db.deleteMetadata(10);
        assertNull(db.getMetadata(10));
    }

    private List<OlafHit> query(int range, Set<Integer> avoid) {
        db.addToQueryQueue(100);
        Map<Long, List<OlafHit>> hits = new HashMap<>();
        db.processQueryQueue(hits, range, avoid);
        return hits.getOrDefault(100L, List.of());
    }

    @Test
    void inclusiveRangeAvoidAndSelectiveDeletion() {
        db.addToStoreQueue(98, 1, 5);
        db.addToStoreQueue(100, 2, 6);
        db.addToStoreQueue(100, 2, 7);
        db.addToStoreQueue(102, 3, 8);
        db.addToStoreQueue(103, 4, 9);
        db.processStoreQueue();
        assertEquals(4, query(2, Set.of()).size());
        assertEquals(2, query(2, Set.of(2)).size());
        db.addToDeleteQueue(100, 2, 7);
        db.processDeleteQueue();
        List<OlafHit> hits = query(0, Set.of());
        assertEquals(1, hits.size());
        assertEquals(6, hits.get(0).t);
        assertEquals(2, hits.get(0).resourceID);
    }

    @Test
    void cancellingAnotherBatchKeepsThisWorkersFingerprints() throws Exception {
        db.addToStoreQueue(100, 1, 5);
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                db.addToStoreQueue(100, 2, 6);
                db.clearStoreQueue();
                db.processStoreQueue();
            }).get();
        } finally {
            worker.shutdown();
        }
        db.processStoreQueue();
        List<OlafHit> hits = query(0, Set.of());
        assertEquals(1, hits.size());
        assertEquals(1, hits.get(0).resourceID);
    }

    @Test
    void failedQueryDoesNotReplayOnNextRequest() {
        db.addToStoreQueue(100, 1, 5);
        db.processStoreQueue();
        db.addToQueryQueue(100);
        assertThrows(UnsupportedOperationException.class,
                () -> db.processQueryQueue(Map.of(), 0, Set.of()));
        assertEquals(1, query(0, Set.of()).size());
    }

    @Test
    void closedIndexReportsTransactionFailures() {
        db.close();
        db.addToStoreQueue(100, 1, 5);
        assertAll(
                () -> assertThrows(org.lmdbjava.Env.AlreadyClosedException.class, db::processStoreQueue),
                () -> assertThrows(org.lmdbjava.Env.AlreadyClosedException.class, () -> db.getMetadata(1)),
                () -> assertThrows(org.lmdbjava.Env.AlreadyClosedException.class, () -> db.deleteMetadata(1)));
    }
}
