package io.paysentinel.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.List;
import java.util.Map;

@Component
public class Intelligence {
    private final JsonNode model;

    public record SegmentProfile(
            String id,
            String label,
            long avgTicketPaise,
            int upiMdrBps,
            int cardMdrBps,
            int merchantMarginBps,
            long avoidedTicketCostPaise,
            int monthlyEligibleFailures) {}

    public static final List<SegmentProfile> SEGMENTS = List.of(
            new SegmentProfile("D2C_HIGH_AOV", "D2C Brands (>₹2,000)", 280000L, 40, 180, 1200, 15000L, 4000),
            new SegmentProfile("TRAVEL_TICKETING", "Travel & Ticketing", 640000L, 40, 190, 600, 22000L, 5500),
            new SegmentProfile("DIAGNOSTICS", "Clinics & Diagnostics", 320000L, 40, 165, 1500, 18000L, 2200),
            new SegmentProfile("EDTECH", "Education & Coaching", 1200000L, 40, 195, 1800, 25000L, 1200));

    public record YieldEstimate(
            String action,
            String method,
            double completionProbability,
            long expectedRecoveredGmvPaise,
            long expectedMarginPaise,
            long expectedRailCostPaise,
            long expectedOpsSavedPaise,
            long expectedNetValuePaise) {}

    public Intelligence(ObjectMapper mapper) {
        JsonNode loaded;
        try (var stream = Intelligence.class.getResourceAsStream("/model.json")) {
            loaded = mapper.readTree(stream);
        } catch (IOException | IllegalArgumentException error) {
            loaded = null;
        }
        model = loaded;
    }

    public boolean ready() {
        return model != null && model.path("forest").size() == 24
                && model.path("recovery").size() == 3;
    }

    public String version() { return ready() ? model.get("version").asText() : "rules"; }

    private double leaf(JsonNode node, double[] x, boolean depth) {
        int n = 0;
        while (node.isArray()) {
            node = node.get(x[node.get(0).asInt()] <= node.get(1).asDouble() ? 2 : 3);
            n++;
        }
        return node.asDouble() + (depth ? n : 0);
    }

    public double[] rank(double health, long amount, int attempts, String method) {
        double[] x = {health, amount / 100.0, attempts, method.equals("UPI") ? 1 : 0};
        double[] result = new double[3];
        int i = 0;
        for (var action : model.get("recovery")) {
            double z = action.get("base").asDouble();
            for (var tree : action.get("trees")) z += .16 * leaf(tree, x, false);
            result[i++] = 1 / (1 + Math.exp(-z));
        }
        return result;
    }

    public double anomaly(double volume, double refunds, double payouts, int links) {
        if (!ready()) return volume >= 3 || refunds >= .3 ? 1 : 0;
        double[] x = {volume, refunds, payouts, links};
        double depth = 0;
        for (var tree : model.get("forest")) depth += leaf(tree, x, true);
        return Math.pow(2, -depth / model.get("forest").size() / model.get("scale").asDouble());
    }

    public static SegmentProfile segment(String id) {
        if (id == null) return SEGMENTS.getFirst();
        return SEGMENTS.stream()
                .filter(s -> s.id().equalsIgnoreCase(id))
                .findFirst()
                .orElse(SEGMENTS.getFirst());
    }

    public List<YieldEstimate> netYield(SegmentProfile seg, double health) {
        double[] probs = ready() ? rank(health, seg.avgTicketPaise(), 1, "UPI") : new double[]{0.50, 0.72, 0.19};
        double upiProb = probs[0];
        double cardProb = probs[1];
        double organicProb = probs[2];
        return List.of(
                buildYield("SWITCH", "CARD", cardProb, organicProb, seg, seg.cardMdrBps(), 0.25),
                buildYield("WAIT", "UPI", upiProb, organicProb, seg, seg.upiMdrBps(), 0.15),
                buildYield("STOP", "NONE", organicProb, organicProb, seg, 0, 0.0));
    }

    private YieldEstimate buildYield(
            String action,
            String method,
            double prob,
            double organicProb,
            SegmentProfile seg,
            int railBps,
            double avoidedShare) {
        long gmv = Math.round(seg.avgTicketPaise() * prob);
        long incrementalGmv = Math.max(0L, Math.round(seg.avgTicketPaise() * (prob - organicProb)));
        long margin = Math.round(incrementalGmv * (seg.merchantMarginBps() / 10000.0));
        long railCost = Math.round(gmv * (railBps / 10000.0));
        long opsSaved = Math.round(seg.avoidedTicketCostPaise() * avoidedShare * Math.max(0.0, prob - organicProb));
        long net = margin + opsSaved - railCost;
        return new YieldEstimate(action, method, prob, gmv, margin, railCost, opsSaved, net);
    }

    public Map<String, Object> mixYieldReport(SegmentProfile seg, double health) {
        var estimates = netYield(seg, health);
        var best = estimates.stream()
                .max(java.util.Comparator.comparingLong(YieldEstimate::expectedNetValuePaise))
                .orElse(estimates.getFirst());
        return Map.of(
                "simulated", true,
                "calibrated", false,
                "model", version(),
                "healthInput", health,
                "segment", seg,
                "estimates", estimates,
                "recommendedAction", best.action(),
                "note", "Illustrative synthetic assumptions (MDR bps conditional on NPCI/merchant rules; not live fee quotes).");
    }
}
