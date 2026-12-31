package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CustomerTypeFromLeadTest {

    @Test
    void bedroomPackageIsHome() {
        assertEquals("Home", OpsWorkflow.customerTypeFromLead(Map.of("package_interest", "Premium (3 bed)")));
    }

    @Test
    void businessWordsInNotes() {
        assertEquals("Business", OpsWorkflow.customerTypeFromLead(Map.of("package_interest", "Custom",
                "notes", "Solar enquiry (website chat): Business / commercial system")));
        assertEquals("Business", OpsWorkflow.customerTypeFromLead(Map.of("notes", "Enquiry (website contact form): Commercial Solar. Hi")));
    }

    @Test
    void homeInNotes() {
        assertEquals("Home", OpsWorkflow.customerTypeFromLead(Map.of("package_interest", "Custom", "notes", "Solar enquiry (website chat): Home; not sure of size")));
    }

    @Test
    void unclearStaysBlank() {
        assertEquals("", OpsWorkflow.customerTypeFromLead(Map.of("package_interest", "Basic Plus")));
        assertEquals("", OpsWorkflow.customerTypeFromLead(Map.of("notes", "Asked to be called back")));
        assertEquals("", OpsWorkflow.customerTypeFromLead(null));
    }
}
