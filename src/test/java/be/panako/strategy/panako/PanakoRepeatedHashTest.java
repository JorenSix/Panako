package be.panako.strategy.panako;

import be.panako.strategy.panako.storage.PanakoStorageMemory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanakoRepeatedHashTest {
    @Test
    void repeatedHashPairsEachQueryPointWithEachReferencePointOnce() {
        PanakoStorageMemory db = new PanakoStorageMemory();
        db.addToStoreQueue(42, 3, 110, 30);
        db.addToStoreQueue(42, 3, 120, 40);
        db.addToStoreQueue(43, 4, 130, 50);
        db.processStoreQueue();
        List<PanakoFingerprint> prints = List.of(
                new PanakoFingerprint(42, 10, 30),
                new PanakoFingerprint(42, 20, 40));

        var matches = PanakoStrategy.queryHits(db, prints, 1, Set.of(4));
        assertEquals(Set.of(3), matches.keySet());
        var hits = matches.get(3);
        assertEquals(4, hits.size());
        for (PanakoFingerprint print : prints) {
            for (int time : List.of(110, 120)) {
                assertEquals(1, hits.stream().filter(hit -> hit.queryTime == print.t1
                        && hit.queryF1 == print.f1 && hit.matchTime == time).count());
            }
        }
    }
}
