package com.empire.investments.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisitRobotTest {
    @Test
    void searchEnginesAreNotVisitorsButPhonesAre() {
        assertTrue(AnalyticsService.isRobot("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"));
        assertTrue(AnalyticsService.isRobot("Mozilla/5.0 (compatible; bingbot/2.0)"));
        assertTrue(AnalyticsService.isRobot("Mozilla/5.0 HeadlessChrome/120.0"));
        assertTrue(AnalyticsService.isRobot(""));
        assertFalse(AnalyticsService.isRobot("Mozilla/5.0 (Linux; Android 13; TECNO KI5q) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"));
        assertFalse(AnalyticsService.isRobot("Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Mobile/15E148 Safari/604.1"));
        assertFalse(AnalyticsService.isRobot("Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/119.0 Mobile Safari/537.36 [FBAN/EMA;FBLC/en_US]"));
    }
}
