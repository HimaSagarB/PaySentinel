package io.paysentinel.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.io.IOException;

@Component
public class Intelligence {
    private final JsonNode model;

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
}
