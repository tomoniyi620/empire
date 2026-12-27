package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** A switch saved with saveSettings only sticks when its key has a default in ops-schema.json (other keys are ignored). */
class SettingsKeysTest {
    @Test
    void everySettingTheCodeSavesHasADefault() throws Exception {
        JsonNode schema = new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/ops/ops-schema.json")));
        JsonNode defaults = schema.get("settings");
        Pattern saved = Pattern.compile("saveSettings\\(Map\\.of\\(\"([A-Za-z0-9_]+)\"");
        List<String> missing = new ArrayList<>();
        int found = 0;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = saved.matcher(Files.readString(p));
                while (m.find()) {
                    found++;
                    if (!defaults.has(m.group(1))) missing.add(m.group(1) + " (" + p.getFileName() + ")");
                }
            }
        }
        assertTrue(found >= 2, "the check found the switches");
        assertTrue(missing.isEmpty(), "saved but never stored, add a default in ops-schema.json settings: " + missing);
    }
}
