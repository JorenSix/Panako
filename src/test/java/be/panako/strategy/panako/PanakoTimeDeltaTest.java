package be.panako.strategy.panako;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanakoTimeDeltaTest {
    private static int mode(int... deltas) {
        List<PanakoMatch> hits = new ArrayList<>();
        for (int delta : deltas) {
            PanakoMatch hit = new PanakoMatch();
            hit.queryTime = 100;
            hit.matchTime = 100 + delta;
            hits.add(hit);
        }
        return PanakoStrategy.mostCommonDeltaTforHitList(hits);
    }

    @Test
    void tiesPreferNearestOffsetRegardlessOfOrder() {
        assertEquals(1, mode(17, 1, 1, 17));
        assertEquals(1, mode(1, 17, 17, 1));
        assertEquals(2, mode(16, 2, 2, 16));
        assertEquals(1, mode(1, -3));
        assertEquals(-3, mode(3, -3));
        assertEquals(0, mode(-20, 0, 30));
    }

    @Test
    void moreFrequentDeltaWinsAndEmptyListReturnsZero() {
        assertEquals(17, mode(17, 1, 17));
        assertEquals(0, mode());
    }
}
