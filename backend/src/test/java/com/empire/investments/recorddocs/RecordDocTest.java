package com.empire.investments.recorddocs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Record documents: safe file names, allowed file types, and the Legal and HR tabs that take documents. */
class RecordDocTest {

    @Test
    void fileNamesAreMadeSafe() {
        assertEquals("contract.pdf", RecordDocController.safeName("C:\\Users\\x\\contract.pdf"));
        assertEquals("passwd", RecordDocController.safeName("../../etc/passwd"));
        assertEquals("document.pdf", RecordDocController.safeName(".pdf"));
        assertEquals("Licence _2026_.pdf", RecordDocController.safeName("Licence <2026>.pdf"));
        assertTrue(RecordDocController.safeName("a".repeat(300) + ".pdf").length() <= 120);
    }

    @Test
    void onlyDocumentTypesAndLegalTabs() {
        assertTrue(RecordDocController.EXTENSIONS.contains(RecordDocController.extension("Permit.PDF")));
        assertTrue(RecordDocController.EXTENSIONS.contains(RecordDocController.extension("letter.docx")));
        assertFalse(RecordDocController.EXTENSIONS.contains(RecordDocController.extension("run.exe")));
        assertFalse(RecordDocController.EXTENSIONS.contains(RecordDocController.extension("page.html")));
        assertTrue(RecordDocController.SHEETS.contains("Compliance_Register"));
        assertFalse(RecordDocController.SHEETS.contains("Payments"));
    }
}
