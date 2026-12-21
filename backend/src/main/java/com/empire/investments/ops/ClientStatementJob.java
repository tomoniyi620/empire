package com.empire.investments.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Makes each fleet client's monthly statement when the month ends (00:30 on the 1st, Lagos time), as a row in
 * Client statements marked "not sent". Admins are told in the notifications until each one is marked sent.
 * Also runs when the server starts, so a month missed while it was off is still made.
 */
@Configuration
@EnableScheduling
public class ClientStatementJob {

    private static final Logger log = LoggerFactory.getLogger(ClientStatementJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService service;

    public ClientStatementJob(OpsService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 30 0 1 * *", zone = "Africa/Lagos")
    public void monthEnd() {
        generate(YearMonth.now(LAGOS).minusMonths(1));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        generate(YearMonth.now(LAGOS).minusMonths(1));
    }

    /** One statement per client with anything to report for the month; never a second one for the same month. */
    public synchronized int generate(YearMonth month) {
        try {
            Map<String, List<Map<String, Object>>> d = service.computedAll();
            Set<String> done = new HashSet<>();
            for (Map<String, Object> st : d.getOrDefault("Auto_Client_Statements", List.of())) {
                LocalDate m = date(st, "month");
                if (m != null && YearMonth.from(m).equals(month)) done.add(str(st, "client").toLowerCase(Locale.ROOT));
            }
            Set<String> clients = new LinkedHashSet<>();
            for (Map<String, Object> c : d.getOrDefault("Auto_Clients", List.of())) if (has(c, "client_name")) clients.add(str(c, "client_name"));
            for (Map<String, Object> f : d.getOrDefault("Auto_Fleet_Cars", List.of())) if (has(f, "client_car_owner")) clients.add(str(f, "client_car_owner"));
            for (Map<String, Object> l : d.getOrDefault("Auto_Client_Loans", List.of())) if (has(l, "client")) clients.add(str(l, "client"));
            int made = 0;
            Set<String> seen = new HashSet<>();
            for (String client : clients) {
                String k = client.toLowerCase(Locale.ROOT);
                if (!seen.add(k) || done.contains(k)) continue;
                if (!ClientStatement.compute(d, client, month).activity) continue;
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("client", client);
                v.put("month", month.atEndOfMonth().toString());
                v.put("sent", "No");
                service.systemCreate("Auto_Client_Statements", v, "monthly-statements");
                made++;
            }
            if (made > 0) log.info("Automobile: made {} client statements for {}", made, month);
            return made;
        } catch (Exception e) {
            log.error("Automobile: could not make client statements for " + month, e);
            return 0;
        }
    }
}
