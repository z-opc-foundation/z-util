package com.zifang.util.visualization.chart;

import java.util.ArrayList;
import java.util.List;

/**
 * 网络拓扑图组件（SVG 输出）
 * 用于可视化神经网络结构，展示神经元节点和层级连接关系
 */
public class NetworkGraph extends Chart {

    private static final int LEFT = 64;
    private static final int RIGHT = 64;
    private static final int TOP = 80;
    private static final int BOTTOM = 48;

    private final List<LayerData> layers = new ArrayList<>();
    private int nodeRadius = 20;

    public NetworkGraph(String title, int width, int height) {
        super(title, width, height);
    }

    public NetworkGraph(String title) {
        this(title, 800, 600);
    }

    public synchronized void addLayer(int layerIndex, int nodeCount, String layerName) {
        if (layerIndex < 0) {
            throw new IllegalArgumentException("layerIndex must be >= 0");
        }
        while (layers.size() <= layerIndex) {
            layers.add(new LayerData());
        }
        LayerData layer = layers.get(layerIndex);
        layer.nodeCount = Math.max(0, nodeCount);
        layer.layerName = layerName == null ? "" : layerName;
    }

    public synchronized void addLayer(int nodeCount, String layerName) {
        addLayer(layers.size(), nodeCount, layerName);
    }

    public synchronized void clear() {
        layers.clear();
    }

    public synchronized void setNodeRadius(int radius) {
        if (radius <= 0) {
            throw new IllegalArgumentException("radius must be positive: " + radius);
        }
        this.nodeRadius = radius;
    }

    public synchronized void setLayerActivations(int layerIndex, List<Double> activations) {
        if (layerIndex < 0 || layerIndex >= layers.size()) {
            throw new IllegalArgumentException("layerIndex out of range: " + layerIndex);
        }
        layers.get(layerIndex).activations = activations == null
                ? new ArrayList<>() : new ArrayList<>(activations);
    }

    @Override
    public synchronized String toSvg() {
        int width = getCanvasWidth();
        int height = getCanvasHeight();
        double plotW = Math.max(1, width - LEFT - RIGHT);
        double plotH = Math.max(1, height - TOP - BOTTOM);

        StringBuilder svg = new StringBuilder(2048);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ").append(width)
                .append(' ').append(height).append("\" width=\"").append(width)
                .append("\" height=\"").append(height).append("\" role=\"img\" aria-label=\"")
                .append(Svg.esc(getTitle())).append("\">");
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>");
        svg.append("<text x=\"").append(LEFT).append("\" y=\"28\" font-size=\"17\" font-weight=\"600\" fill=\"#111827\">")
                .append(Svg.esc(getTitle())).append("</text>");
        svg.append("<g font-family=\"-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'PingFang SC','Microsoft YaHei',sans-serif\">");

        if (layers.isEmpty() || totalNodes() == 0) {
            svg.append("<text x=\"").append(width / 2.0).append("\" y=\"").append(height / 2.0)
                    .append("\" text-anchor=\"middle\" font-size=\"14\" fill=\"#9ca3af\">")
                    .append("No network data. Call addLayer() first.</text>");
            svg.append("</g></svg>\n");
            return svg.toString();
        }

        int layerCount = layers.size();
        double[] layerX = new double[layerCount];
        for (int l = 0; l < layerCount; l++) {
            layerX[l] = LEFT + plotW * (l + 1) / (layerCount + 1.0);
        }
        double[][] nodeY = new double[layerCount][];
        double centerY = TOP + plotH / 2.0;
        for (int l = 0; l < layerCount; l++) {
            int count = layers.get(l).nodeCount;
            nodeY[l] = new double[count];
            double spacing = count <= 1 ? 0 : Math.min(nodeRadius * 2 + 18, (plotH - nodeRadius * 2) / (count - 1));
            for (int i = 0; i < count; i++) {
                nodeY[l][i] = centerY + (i - (count - 1) / 2.0) * spacing;
            }
        }

        svg.append("<g stroke=\"#94a3b8\" stroke-opacity=\"0.35\" stroke-width=\"1\">");
        for (int l = 0; l < layerCount - 1; l++) {
            int from = layers.get(l).nodeCount;
            int to = layers.get(l + 1).nodeCount;
            if (from * to > 2000) {
                continue;
            }
            for (int i = 0; i < from; i++) {
                for (int j = 0; j < to; j++) {
                    svg.append("<line x1=\"").append(Svg.num(layerX[l])).append("\" y1=\"")
                            .append(Svg.num(nodeY[l][i])).append("\" x2=\"").append(Svg.num(layerX[l + 1]))
                            .append("\" y2=\"").append(Svg.num(nodeY[l + 1][j])).append("\"/>");
                }
            }
        }
        svg.append("</g>");

        for (int l = 0; l < layerCount; l++) {
            LayerData layer = layers.get(l);
            for (int i = 0; i < layer.nodeCount; i++) {
                double cx = layerX[l];
                double cy = nodeY[l][i];
                Double activation = i < layer.activations.size() ? layer.activations.get(i) : null;
                String fill = heatColor(activation);
                svg.append("<circle cx=\"").append(Svg.num(cx)).append("\" cy=\"").append(Svg.num(cy))
                        .append("\" r=\"").append(nodeRadius).append("\" fill=\"").append(fill)
                        .append("\" stroke=\"#1f2937\" stroke-width=\"1.5\"><title>")
                        .append(Svg.esc(layer.layerName)).append('[').append(i).append("]")
                        .append(activation == null ? "" : "=" + Svg.num(activation))
                        .append("</title></circle>");
                svg.append("<text x=\"").append(Svg.num(cx)).append("\" y=\"").append(Svg.num(cy + 4))
                        .append("\" text-anchor=\"middle\" font-size=\"").append(Math.min(12, nodeRadius))
                        .append("\" fill=\"#ffffff\">").append(i).append("</text>");
            }
            if (!layer.layerName.isEmpty()) {
                svg.append("<text x=\"").append(Svg.num(layerX[l])).append("\" y=\"52\" text-anchor=\"middle\" ")
                        .append("font-size=\"12\" font-weight=\"600\" fill=\"#111827\">")
                        .append(Svg.esc(layer.layerName)).append("</text>");
            }
            svg.append("<text x=\"").append(Svg.num(layerX[l])).append("\" y=\"68\" text-anchor=\"middle\" ")
                    .append("font-size=\"11\" fill=\"#6b7280\">(").append(layer.nodeCount).append(")</text>");
        }

        svg.append("</g></svg>\n");
        return svg.toString();
    }

    private int totalNodes() {
        int total = 0;
        for (LayerData layer : layers) {
            total += layer.nodeCount;
        }
        return total;
    }

    private String heatColor(Double activation) {
        if (activation == null || !Double.isFinite(activation)) {
            return "#64748b";
        }
        double clamped = Math.max(0, Math.min(1, activation));
        long hue = Math.round(240 * (1 - clamped));
        return "hsl(" + hue + ",70%,50%)";
    }

    private static class LayerData {
        int nodeCount;
        String layerName = "";
        List<Double> activations = new ArrayList<>();
    }
}
