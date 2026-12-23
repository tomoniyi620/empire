package com.empire.investments.marketing;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class MarketingFileTest {

    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    @Test
    void recognisesSharedFileTypesFromTheirFirstBytes() {
        assertEquals("video/mp4", MarketingService.sniff(b(0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm')));
        assertEquals("video/quicktime", MarketingService.sniff(b(0, 0, 0, 0x14, 'f', 't', 'y', 'p', 'q', 't', ' ', ' ')));
        assertEquals("video/webm", MarketingService.sniff(b(0x1A, 0x45, 0xDF, 0xA3, 1)));
        assertEquals("image/jpeg", MarketingService.sniff(b(0xFF, 0xD8, 0xFF, 0xE0)));
        assertEquals("image/png", MarketingService.sniff(b(0x89, 'P', 'N', 'G', 0x0D)));
        assertEquals("application/pdf", MarketingService.sniff("%PDF-1.7".getBytes(StandardCharsets.US_ASCII)));
        assertNull(MarketingService.sniff("<html>".getBytes(StandardCharsets.US_ASCII)));
        assertNull(MarketingService.sniff(b(0x4D, 0x5A, 0x90, 0)));
    }

    @Test
    void acceptsOnlyVideosPicturesAndPdfs() {
        assertEquals("VIDEO", MarketingService.kindOf("video/webm", "a.webm"));
        assertEquals("VIDEO", MarketingService.kindOf("", "Empire-portrait.mp4"));
        assertEquals("IMAGE", MarketingService.kindOf("image/png", "x.png"));
        assertEquals("PDF", MarketingService.kindOf("application/pdf", "flier.pdf"));
        assertNull(MarketingService.kindOf("application/x-msdownload", "setup.exe"));
        assertNull(MarketingService.kindOf("text/html", "page.html"));
    }

    @Test
    void cleansFileNames() {
        assertEquals("evil.mp4", MarketingService.safeName("../../etc/evil.mp4"));
        assertEquals("a_b.mp4", MarketingService.safeName("C:\\x\\a<b.mp4"));
        assertEquals("file", MarketingService.safeName(null));
    }
}
