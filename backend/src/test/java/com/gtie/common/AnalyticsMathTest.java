package com.gtie.common;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AnalyticsMathTest {
    private Map<Integer, Double> series(double... values) {
        Map<Integer, Double> m = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i++) if (!Double.isNaN(values[i])) m.put(2021 + i, values[i]);
        return m;
    }

    @Test void cagrBasic() {
        assertEquals(10.6682, AnalyticsMath.cagr(series(100, 110, 120, 130, 150)), 0.001);
    }
    @Test void cagrUndefinedOnZeroBaseOrGap() {
        assertNull(AnalyticsMath.cagr(series(0, 10, 20)));
        assertNull(AnalyticsMath.cagr(series(100, Double.NaN, 120, 130)));
        assertNull(AnalyticsMath.cagr(series(100)));
    }
    @Test void yoyAndVolatility() {
        assertEquals(10.0, AnalyticsMath.yoy(series(100, 110)), 0.0001);
        assertNull(AnalyticsMath.yoy(series(100, Double.NaN, 130)));
        assertNotNull(AnalyticsMath.volatilityPct(series(100, 110, 120, 130, 150)));
        assertNull(AnalyticsMath.volatilityPct(series(100, 110)));
    }
    @Test void hhiAndCr3() {
        // 50^2 + 30^2 + 20^2 = 2500 + 900 + 400 = 3800
        assertEquals(3800.0, AnalyticsMath.hhi(List.of(50.0, 30.0, 20.0)), 0.0001);
        assertEquals(100.0, AnalyticsMath.topNShare(List.of(50.0, 30.0, 20.0), 3), 0.0001);
        assertEquals(80.0, AnalyticsMath.topNShare(List.of(50.0, 30.0, 20.0), 2), 0.0001);
    }
    @Test void percentileScoringAndSignal() {
        assertEquals(100.0, AnalyticsMath.percentile(30.0, List.of(10.0, 20.0, 30.0)), 0.0001);
        assertEquals(0.0, AnalyticsMath.percentile(10.0, List.of(10.0, 20.0, 30.0)), 0.0001);
        assertEquals(50.0, AnalyticsMath.percentile(15.0, List.of(15.0)), 0.0001);
        assertEquals(0.0, AnalyticsMath.percentile(null, List.of(1.0, 2.0)), 0.0001);
        assertEquals("STRONG", AnalyticsMath.signal(65));
        assertEquals("MODERATE", AnalyticsMath.signal(45));
        assertEquals("LIMITED", AnalyticsMath.signal(44.9));
    }
    @Test void concentrationBands() {
        assertEquals("LOW", AnalyticsMath.concentrationBand(1499.99));
        assertEquals("MODERATE", AnalyticsMath.concentrationBand(1500.0));
        assertEquals("HIGH", AnalyticsMath.concentrationBand(2500.0));
        assertEquals("UNKNOWN", AnalyticsMath.concentrationBand(null));
    }
}
