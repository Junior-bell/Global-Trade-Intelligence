package com.gtie.common;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Pure, unit-tested analytical formulas used across GTIE modules. */
public final class AnalyticsMath {
    private AnalyticsMath() {}

    /** CAGR in percent. Requires a positive starting value, at least 2 years, and no missing year in between. */
    public static Double cagr(Map<Integer, ? extends Number> series) {
        TreeMap<Integer, Double> s = clean(series);
        if (s.size() < 2) return null;
        int first = s.firstKey(), last = s.lastKey();
        for (int y = first; y <= last; y++) if (!s.containsKey(y)) return null;
        double start = s.get(first), end = s.get(last);
        if (start <= 0 || end < 0) return null;
        int periods = last - first;
        return (Math.pow(end / start, 1.0 / periods) - 1.0) * 100.0;
    }

    public static Double yoy(Map<Integer, ? extends Number> series) {
        TreeMap<Integer, Double> s = clean(series);
        if (s.size() < 2) return null;
        int last = s.lastKey();
        Double prev = s.get(last - 1), cur = s.get(last);
        if (prev == null || cur == null || prev <= 0) return null;
        return ((cur - prev) / prev) * 100.0;
    }

    public static Double yoyFor(Map<Integer, ? extends Number> series, int year) {
        TreeMap<Integer, Double> s = clean(series);
        Double prev = s.get(year - 1), cur = s.get(year);
        if (prev == null || cur == null || prev <= 0) return null;
        return ((cur - prev) / prev) * 100.0;
    }

    /** Coefficient of variation (sample standard deviation / mean * 100) over available years; needs >= 3 points. */
    public static Double volatilityPct(Map<Integer, ? extends Number> series) {
        List<Double> vals = new ArrayList<>(clean(series).values());
        Collections.sort(vals);
        if (vals.size() < 3) return null;
        double mean = vals.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        if (mean <= 0) return null;
        double sumSq = vals.stream().mapToDouble(v -> Math.pow(v - mean, 2)).sum();
        double sd = Math.sqrt(sumSq / (vals.size() - 1));
        return sd / mean * 100.0;
    }

    /** HHI on 0-10,000 scale from percentage shares. */
    public static Double hhi(List<Double> sharesPct) {
        if (sharesPct == null || sharesPct.isEmpty()) return null;
        double sum = 0;
        for (double s : sharesPct) if (s > 0) sum += s * s;
        return sum;
    }

    /** Sum of the largest n percentage shares. */
    public static Double topNShare(List<Double> sharesPct, int n) {
        if (sharesPct == null || sharesPct.isEmpty()) return null;
        List<Double> sorted = new ArrayList<>(sharesPct);
        sorted.sort(Collections.reverseOrder());
        double sum = 0;
        for (int i = 0; i < Math.min(n, sorted.size()); i++) if (sorted.get(i) > 0) sum += sorted.get(i);
        return sum;
    }

    /** Percentile rank 0-100 within the supplied population. Single candidate gets a neutral 50. */
    public static double percentile(Double value, List<Double> population) {
        if (value == null || population == null || population.isEmpty()) return 0.0;
        long less = population.stream().filter(v -> v != null && v < value).count();
        long equal = population.stream().filter(v -> v != null && Double.compare(v, value) == 0).count();
        int n = population.size();
        if (n <= 1) return 50.0;
        // mid-rank of ties, scaled to 0..100
        double rank = less + (equal - 1) / 2.0;
        return Math.max(0, Math.min(100, rank / (n - 1) * 100.0));
    }

    public static String signal(double score) {
        if (score >= 65) return "STRONG";
        if (score >= 45) return "MODERATE";
        return "LIMITED";
    }

    public static String concentrationBand(Double hhi) {
        if (hhi == null) return "UNKNOWN";
        if (hhi < 1500) return "LOW";
        if (hhi < 2500) return "MODERATE";
        return "HIGH";
    }

    private static TreeMap<Integer, Double> clean(Map<Integer, ? extends Number> series) {
        TreeMap<Integer, Double> out = new TreeMap<>();
        if (series != null) series.forEach((k, v) -> { if (k != null && v != null) out.put(k, v.doubleValue()); });
        return out;
    }

    public static BigDecimal round(Double v, int scale) {
        return v == null ? null : BigDecimal.valueOf(v).setScale(scale, java.math.RoundingMode.HALF_UP);
    }
}
