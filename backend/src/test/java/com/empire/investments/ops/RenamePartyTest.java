package com.empire.investments.ops;

import com.empire.investments.model.User;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Rename everywhere: a login's main name and its names in each role follow the new name; other names stay. */
class RenamePartyTest {

    @Test
    void loginNamesFollowTheRename() {
        User u = new User();
        u.setPartyName("Omotoye Omoniyi");
        u.setPartyNameFor(User.Role.AUTO_CUSTOMER, "Omotoye A. Omoniyi");
        u.addExtraName(User.Role.CUSTOMER, "omotoye omoniyi school");
        assertTrue(u.renameParty("omotoye omoniyi", "Tope Omoniyi"));
        assertEquals("Tope Omoniyi", u.getPartyName());
        assertEquals("Omotoye A. Omoniyi", u.partyNameFor(User.Role.AUTO_CUSTOMER)); // a different name: kept
        assertTrue(u.hasNameFor(User.Role.CUSTOMER, "omotoye omoniyi school"));
        assertTrue(u.renameParty("Omotoye A. Omoniyi", "Tope A. Omoniyi"));
        assertEquals("Tope A. Omoniyi", u.partyNameFor(User.Role.AUTO_CUSTOMER));
        assertTrue(u.renameParty("Omotoye Omoniyi School", "Tope Omoniyi School"));
        assertTrue(u.hasNameFor(User.Role.CUSTOMER, "Tope Omoniyi School"));
        assertFalse(u.renameParty("Nobody", "Someone"));
    }
}
