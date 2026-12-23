package com.empire.investments.assistant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Claude calls are priced from their tokens and web searches. */
class ClaudeMeterTest {
    @Test
    void pricesTokensAndSearches() {
        // 10,000 input + 2,000 output = 0.04 + 0.04
        assertEquals(0.08, ClaudeMeter.price(10_000, 2_000, 0, 0, 0), 1e-9);
        // cache: 4,000 written (5/M) + 4,000 read (0.20/M), and 3 web searches at 1 cent
        assertEquals(0.02 + 0.0008 + 0.03, ClaudeMeter.price(0, 0, 4_000, 4_000, 3), 1e-9);
    }

    @Test
    void autoReloadKeepsTheBalanceUp() {
        assertEquals(19.77 - 3, ClaudeMeter.estimate(19.77, 3, 0, 0)[0], 1e-9);
        // $19.77, then $16 spent: it fell to $3.77, below $5, so the card topped it up to $20 once
        double[] b = ClaudeMeter.estimate(19.77, 16, 5, 20);
        assertEquals(20, b[0], 1e-9);
        assertEquals(1, b[1], 1e-9);
        assertEquals(20 - 3.77, b[2], 1e-9);
        assertEquals(17.77, ClaudeMeter.estimate(19.77, 2, 5, 20)[0], 1e-9);
        assertEquals(0, ClaudeMeter.estimate(19.77, 2, 5, 20)[1], 1e-9);
    }
}
