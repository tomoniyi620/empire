package com.empire.investments.talk;

import com.empire.investments.model.User;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class TalkChannelsTest {

    private static User u(String name, User.Role role, User.Department dept) {
        User x = new User();
        x.setUsername(name);
        x.setRole(role);
        x.setDepartment(dept);
        x.setActive(true);
        return x;
    }

    private final User sales = u("sola", User.Role.STAFF, User.Department.SALES);
    private final User ops = u("obi", User.Role.STAFF, User.Department.OPERATIONS);
    private final User admin = u("ada", User.Role.ADMIN, null);
    private final User cust = u("cust1", User.Role.CUSTOMER, null);
    private final User cust2 = u("cust2", User.Role.CUSTOMER, null);
    private final User tech = u("tech1", User.Role.TECHNICIAN, null);
    private final User mkt = u("mkt1", User.Role.MARKETER, null);
    private final Map<String, User> all = new HashMap<>();
    {
        for (User x : List.of(sales, ops, admin, cust, cust2, tech, mkt)) all.put(x.getUsername(), x);
    }
    private final Function<String, User> find = all::get;

    @Test
    void customersAndMarketersReachSalesPrivately() {
        assertTrue(TalkChannels.member(cust, "help-cust1", find));
        assertTrue(TalkChannels.member(sales, "help-cust1", find));
        assertTrue(TalkChannels.member(admin, "help-cust1", find));
        assertFalse(TalkChannels.member(cust2, "help-cust1", find), "one customer never hears another");
        assertFalse(TalkChannels.member(ops, "help-cust1", find), "a customer's line goes to Sales");
        assertTrue(TalkChannels.member(sales, "help-mkt1", find));
        assertFalse(TalkChannels.member(cust, "staff", find));
        assertFalse(TalkChannels.member(cust, "field", find));
    }

    @Test
    void techniciansTalkWithOperations() {
        assertTrue(TalkChannels.member(tech, "help-tech1", find));
        assertTrue(TalkChannels.member(ops, "help-tech1", find));
        assertTrue(TalkChannels.member(sales, "help-tech1", find), "Sales backs up a technician's line");
        assertEquals(java.util.EnumSet.of(User.Department.OPERATIONS, User.Department.SAFETY), TalkChannels.firstAnswer(User.Role.TECHNICIAN));
        assertTrue(TalkChannels.member(tech, "field", find));
        assertTrue(TalkChannels.member(ops, "field", find));
        assertFalse(TalkChannels.member(sales, "field", find));
        assertTrue(TalkChannels.member(tech, TalkChannels.dm("tech1", "obi"), find));
        assertFalse(TalkChannels.member(tech, TalkChannels.dm("tech1", "sola"), find), "a technician talks one-to-one with Operations only");
        assertFalse(TalkChannels.member(tech, "staff", find));
    }

    private final TalkChannels.Facts facts = new TalkChannels.Facts() {
        public boolean paidMarketer(User u) { return u.getUsername().startsWith("paid"); }
        public TalkChannels.Job job(String wo) {
            return wo.equals("WO-1") ? new TalkChannels.Job("WO-1", "Tech One", "Cust One", true)
                    : wo.equals("WO-2") ? new TalkChannels.Job("WO-2", "Tech One", "Cust One", false) : null;
        }
        public List<TalkChannels.Job> openJobs() { return List.of(job("WO-1")); }
    };

    @Test
    void marketersReachSalesButOnlyPaidOnesTalkToEachOther() {
        User paid1 = u("paid1", User.Role.MARKETER, null), paid2 = u("paid2", User.Role.MARKETER, null);
        all.put("paid1", paid1);
        all.put("paid2", paid2);
        assertTrue(TalkChannels.member(mkt, "help-mkt1", find, facts), "a freelance marketer still has the Sales helpdesk");
        assertFalse(TalkChannels.member(mkt, "paid-marketers", find, facts));
        assertFalse(TalkChannels.member(mkt, TalkChannels.dm("mkt1", "paid1"), find, facts));
        assertTrue(TalkChannels.member(paid1, "paid-marketers", find, facts));
        assertTrue(TalkChannels.member(paid1, TalkChannels.dm("paid1", "paid2"), find, facts));
        assertTrue(TalkChannels.member(sales, "paid-marketers", find, facts));
        assertFalse(TalkChannels.member(ops, "paid-marketers", find, facts));
        assertTrue(TalkChannels.fixed(paid1, facts).contains("paid-marketers"));
        assertFalse(TalkChannels.fixed(mkt, facts).contains("paid-marketers"));
    }

    @Test
    void technicianAndCustomerTalkOnlyOnAnApprovedJob() {
        User t = u("t1", User.Role.TECHNICIAN, null);
        t.setPartyName("Tech One");
        User c = u("c1", User.Role.CUSTOMER, null);
        c.setPartyName("Cust One");
        assertTrue(TalkChannels.member(t, "job-WO-1", find, facts));
        assertTrue(TalkChannels.member(c, "job-WO-1", find, facts));
        assertTrue(TalkChannels.member(ops, "job-WO-1", find, facts));
        assertFalse(TalkChannels.member(cust2, "job-WO-1", find, facts), "another customer");
        assertFalse(TalkChannels.member(sales, "job-WO-1", find, facts));
        assertFalse(TalkChannels.member(t, "job-WO-2", find, facts), "not approved to install, or finished");
        assertTrue(TalkChannels.fixed(c, facts).contains("job-WO-1"));
        assertFalse(TalkChannels.member(c, TalkChannels.dm("c1", "t1"), find, facts), "no private line outside the job");
    }

    @Test
    void staffChannels() {
        assertTrue(TalkChannels.member(sales, "staff", find));
        assertTrue(TalkChannels.member(sales, "dept-SALES", find));
        assertFalse(TalkChannels.member(sales, "dept-FINANCE", find));
        assertTrue(TalkChannels.member(admin, "dept-FINANCE", find));
        String dm = TalkChannels.dm("sola", "obi");
        assertTrue(TalkChannels.member(sales, dm, find));
        assertTrue(TalkChannels.member(ops, dm, find));
        assertFalse(TalkChannels.member(admin, dm, find), "a one-to-one channel is for the two people");
        assertFalse(TalkChannels.member(cust, TalkChannels.dm("cust1", "sola"), find));
        User gone = u("old", User.Role.STAFF, User.Department.SALES);
        gone.setActive(false);
        assertFalse(TalkChannels.member(gone, "staff", find));
    }

    @Test
    void namesAndFixedLists() {
        assertEquals(List.of("help-cust1"), TalkChannels.fixed(cust));
        assertEquals(List.of("help-tech1", "field"), TalkChannels.fixed(tech));
        assertTrue(TalkChannels.fixed(ops).containsAll(List.of("staff", "field", "dept-OPERATIONS")));
        assertEquals("Empire helpdesk (Sales)", TalkChannels.title(cust, "help-cust1", find));
        assertEquals("Helpdesk: cust1 (Customer)", TalkChannels.title(sales, "help-cust1", find));
        assertEquals("obi", TalkChannels.title(sales, TalkChannels.dm("sola", "obi"), find));
    }

    @Test
    void onlyVoiceRecordingsAreKept() {
        assertEquals("audio/webm", TalkService.cleanType("audio/webm;codecs=opus"));
        assertEquals("audio/mp4", TalkService.cleanType("audio/mp4"));
        assertThrows(RuntimeException.class, () -> TalkService.cleanType("text/html"));
    }
}
