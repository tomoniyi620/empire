package com.empire.investments.docview;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a quote or invoice shows once the customer has opened the link sent to them. */
class DocViewTextTest {

    @Test
    void openedOnceAndAgain() {
        LocalDateTime first = LocalDateTime.of(2026, 12, 23, 9, 5), last = LocalDateTime.of(2026, 12, 24, 18, 30);
        assertEquals("Opened 23 Dec 2026, 09:05", DocViewService.viewedText(first, first, 1));
        assertEquals("Opened 23 Dec 2026, 09:05 · 3 times, last 24 Dec 2026, 18:30", DocViewService.viewedText(first, last, 3));
    }
}
