package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Import the GPS tracker's "Monthly Mileage" report (iTrackSafeX, PDF) into the Odometer tab: one row per fleet car
 * for the month, dated the month's last day, with the km driven that month. Cars are matched by plate number
 * (the tracker names them like "CAMRY(BWR157EY)"). Importing the same month again updates those rows.
 */
@RestController
@RequestMapping("/api/ops/auto")
public class MileageImport {

    static final String SHEET = "Auto_Odometer", BY = "GPS tracker import";

    private final OpsService service;
    private final OpsAccess access;

    public MileageImport(OpsService service, OpsAccess access) {
        this.service = service;
        this.access = access;
    }

    /** One car in the report. */
    record Car(String name, String plate, String deviceId, double km) {}

    record Report(YearMonth month, List<Car> cars) {}

    private static final Pattern NAME_ROW = Pattern.compile("^\\s*\\d+\\s+(\\S.*?)\\s+(\\d{6,})\\b.*$");
    private static final Pattern MONTH = Pattern.compile("(\\d{4})/(\\d{1,2})/\\d{1,2}\\s*\\(km\\)");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

    /** Reads the report's text: the car list (name, device ID), then the "Total Mileage(km)" column in the same order. */
    static Report parse(List<String> pages) {
        List<String[]> names = new ArrayList<>();
        List<Double> totals = new ArrayList<>();
        YearMonth month = null;
        boolean inTotals = false;
        for (String page : pages) {
            for (String line : page.split("\\r?\\n")) {
                if (month == null) {
                    Matcher m = MONTH.matcher(line);
                    if (m.find()) month = YearMonth.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
                }
                if (line.contains("Total Mileage")) { inTotals = true; continue; }
                if (inTotals) {
                    String t = line.trim();
                    if (t.isEmpty()) continue;
                    Matcher n = NUMBER.matcher(t);
                    if (!t.matches("[-\\d.\\s]+") || !n.find()) { inTotals = false; continue; }
                    totals.add(Double.parseDouble(n.group()));
                    continue;
                }
                if (names.size() < 500 && totals.isEmpty()) {
                    Matcher m = NAME_ROW.matcher(line);
                    if (m.matches()) names.add(new String[]{m.group(1).trim(), m.group(2)});
                }
            }
        }
        if (names.isEmpty() || totals.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This does not look like the tracker's Monthly Mileage report (no cars or totals found).");
        if (month == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not tell which month the report is for.");
        List<Car> cars = new ArrayList<>();
        for (int i = 0; i < names.size() && i < totals.size(); i++) {
            String name = names.get(i)[0];
            Matcher p = Pattern.compile("\\(([^)]+)\\)").matcher(name);
            cars.add(new Car(name, p.find() ? p.group(1) : name, names.get(i)[1], totals.get(i)));
        }
        return new Report(month, cars);
    }

    static String plateKey(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    static List<String> pdfPages(byte[] pdf) {
        try {
            PdfReader r = new PdfReader(pdf);
            PdfTextExtractor x = new PdfTextExtractor(r);
            List<String> pages = new ArrayList<>();
            for (int i = 1; i <= r.getNumberOfPages(); i++) pages.add(x.getTextFromPage(i));
            r.close();
            return pages;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read this PDF. Download the Monthly Mileage report from the tracker again.");
        }
    }

    /** Preview (apply=false) or import (apply=true) one monthly report. */
    @PostMapping("/mileage-import")
    public Map<String, Object> importReport(@RequestParam("file") MultipartFile file, @RequestParam(defaultValue = "false") boolean apply,
                                            @AuthenticationPrincipal UserDetails principal) throws java.io.IOException {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, SHEET)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can view but not add to the Odometer tab");
        if (file.isEmpty() || file.getSize() > 10_000_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the report PDF (under 10 MB)");
        Report rep = parse(pdfPages(file.getBytes()));

        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, Map<String, Object>> byPlate = new HashMap<>();
        for (Map<String, Object> f : d.getOrDefault("Auto_Fleet_Cars", List.of()))
            if (has(f, "plate_number")) byPlate.put(plateKey(str(f, "plate_number")), f);
        String monthEnd = rep.month().atEndOfMonth().toString();

        List<Map<String, Object>> lines = new ArrayList<>();
        int added = 0, updated = 0;
        for (Car car : rep.cars()) {
            Map<String, Object> f = byPlate.get(plateKey(car.plate()));
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("name", car.name());
            line.put("plate", car.plate());
            line.put("km", Math.round(car.km() * 100) / 100.0);
            if (f == null) {
                line.put("fleet_car_id", "");
                line.put("action", "No fleet car with this plate: skipped");
                lines.add(line);
                continue;
            }
            String fleetId = str(f, "fleet_car_id");
            line.put("fleet_car_id", fleetId);
            line.put("vehicle", str(f, "vehicle_year_make_model"));
            Map<String, Object> existing = null;
            for (Map<String, Object> o : d.getOrDefault(SHEET, List.of()))
                if (fleetId.equalsIgnoreCase(str(o, "fleet_car_id")) && monthEnd.equals(str(o, "date")) && has(o, "km_driven_month")) existing = o;
            line.put("action", existing == null ? "Add" : "Update " + str(existing, "reading_no"));
            if (apply) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("date", monthEnd);
                v.put("fleet_car_id", fleetId);
                v.put("km_driven_month", Math.round(car.km() * 100) / 100.0);
                v.put("recorded_by", BY + ": " + u.getUsername());
                v.put("notes", "iTrackSafeX Monthly Mileage " + rep.month() + ", device " + car.deviceId());
                if (existing == null) { service.create(SHEET, v, u); added++; }
                else { service.update(SHEET, str(existing, "_key"), v, u); updated++; }
            }
            lines.add(line);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("month", rep.month().toString());
        out.put("monthName", rep.month().getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + rep.month().getYear());
        out.put("cars", lines);
        out.put("applied", apply);
        out.put("added", added);
        out.put("updated", updated);
        return out;
    }
}
