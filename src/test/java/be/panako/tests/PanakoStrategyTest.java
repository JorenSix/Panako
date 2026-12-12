package be.panako.tests;

import be.panako.strategy.panako.storage.PanakoHit;
import be.panako.strategy.panako.storage.PanakoStorageKV;
import be.panako.util.Config;
import be.panako.util.Key;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class PanakoStrategyTest {
    @Test
    void deleteOnlyTheSelectedFrequency(@TempDir Path temp) {
        String folder = Config.get(Key.PANAKO_LMDB_FOLDER);
        Config.set(Key.PANAKO_LMDB_FOLDER, temp.toString());
        PanakoStorageKV db = new PanakoStorageKV();
        try {
            db.addToStoreQueue(42, 8, 120, 21);
            db.addToStoreQueue(42, 8, 120, 22);
            db.processStoreQueue();
            db.addToDeleteQueue(42, 8, 120, 21);
            db.processDeleteQueue();
            db.addToQueryQueue(42);
            Map<Long, List<PanakoHit>> hits = new HashMap<>();
            db.processQueryQueue(hits, 0, Set.of());
            assertEquals(1, hits.get(42L).size());
            PanakoHit hit = hits.get(42L).get(0);
            assertEquals(22, hit.f);
            assertEquals(120, hit.t);
            assertEquals(8, hit.resourceID);
        } finally {
            db.close();
            Config.set(Key.PANAKO_LMDB_FOLDER, folder);
        }
    }

    @Test
    void workersCommitOnlyTheirOwnBatches(@TempDir Path temp) throws Exception {
        String folder = Config.get(Key.PANAKO_LMDB_FOLDER);
        Config.set(Key.PANAKO_LMDB_FOLDER, temp.toString());
        PanakoStorageKV db = new PanakoStorageKV();
        ExecutorService workers = Executors.newFixedThreadPool(4);
        try {
            CyclicBarrier ready = new CyclicBarrier(4);
            List<Future<?>> tasks = new ArrayList<>();
            for (int id = 1; id <= 4; id++) {
                int resource = id;
                tasks.add(workers.submit(() -> {
                    db.addToStoreQueue(42, resource, 120, 21);
                    ready.await(10, TimeUnit.SECONDS);
                    db.processStoreQueue();
                    db.addToDeleteQueue(42, resource, 120, 21);
                    ready.await(10, TimeUnit.SECONDS);
                    if (resource % 2 == 0) db.processDeleteQueue();
                    return null;
                }));
            }
            for (Future<?> task : tasks) task.get();
            Map<Long, List<PanakoHit>> hits = new HashMap<>();
            db.addToQueryQueue(42);
            db.processQueryQueue(hits, 0, Set.of());
            assertEquals(2, hits.get(42L).size());
            assertEquals(1, hits.get(42L).get(0).resourceID);
            assertEquals(3, hits.get(42L).get(1).resourceID);
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
            db.close();
            Config.set(Key.PANAKO_LMDB_FOLDER, folder);
        }
    }
}
