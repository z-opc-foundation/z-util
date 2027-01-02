package com.zifang.util.visualization.chart;

import java.util.ArrayList;
import java.util.List;

/**
 * 条形图组件（SVG 输出）
 * 用于可视化分类数据的分布，支持多系列数据展示、坐标轴标签、图例和网格线
 */
public class BarChart extends Chart {

    private static final int LEFT = 64;
    private static final int RIGHT = 24;
    private static final int TOP = 64;
    private static final int BOTTOM = 56;
    private static final int TICKS = 5;

    private final List<ChartSeries> seriesList = new ArrayList<>();
    private String xAxisLabel = "";
    private String yAxisLabel = "Value";

    public BarChart(String title, int width, int height) {
        super(title, width, height);
    }

    public BarChart(String title) {
        this(title, 800, 600);
    }

    public synchronized void addSeries(ChartSeries series) {
        seriesList.add(series);
    }

    public synchronized void addSeries(String name, List<Double> data) {
        addSeries(new ChartSeries(name, data));
    }

    public synchronized void addData(String seriesName, double value) {
        ChartSeries series = findSeries(seriesName);
        if (series == null) {
            series = new ChartSeries(seriesName);
            seriesList.add(series);
        }
        series.addData(value);
    }

    public synchronized void clear() {
        for (ChartSeries series : seriesList) {
            series.clear();
        }
    }

    public synchronized void setAxisLabels(String xAxisLabel, String yAxisLabel) {
        this.xAxisLabel = xAxisLabel == null ? "" : xAxisLabel;
        this.yAxisLabel = yAxisLabel == null ? "" : yAxisLabel;
    }

    @Override
    public synchronized String toSvg() {
        int width = getCanvasWidth();
        int height = getCanvasHeight();
        int plotW = Math.max(1, width - LEFT - RIGHT);
        int plotH = Math.max(1, height - TOP - BOTTOM);

        int categories = maxSize();
        double min = 0;
        double max = 0;
        boolean hasData = false;
        for (ChartSeries series : seriesList) {
            for (int i = 0; i < series.size(); i++) {
                double v = series.getData(i);
                if (!Double.isFinite(v)) {
                    continue;
                }
                if (!hasData) {
                    min = v;
                    max = v;
                    hasData = true;
                } else {
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
            }
        }
        double yMin = Math.min(0, min);
        double yMax = Math.max(0, max);
        if (yMax == yMin) {
            yMax = yMin + 1;
        }

        StringBuilder svg = new StringBuilder(2048);
        appendOpen(svg, width, height);
        for (int i = 0; i <= TICKS; i++) {
            double value = yMin + (yMax - yMin) * i / TICKS;
            double y = TOP + plotH - plotH * i / (double) TICKS;
            svg.append("<line x1=\"").append(LEFT).append("\" y1=\"").append(Svg.num(y))
                    .append("\" x2=\"").append(LEFT + plotW).append("\" y2=\"").append(Svg.num(y))
                    .append("\" stroke=\"#e5e7eb\" stroke-width=\"1\"/>");
            svg.append("<text x=\"").append(LEFT - 8).append("\" y=\"").append(Svg.num(y + 4))
                    .append("\" text-anchor=\"end\" font-size=\"11\" fill=\"#6b7280\">")
                    .append(Svg.esc(Svg.tickLabel(value))).append("</text>");
        }
        svg.append("<line x1=\"").append(LEFT).append("\" y1=\"").append(TOP)
                .append("\" x2=\"").append(LEFT).append("\" y2=\"").append(TOP + plotH)
                .append("\" stroke=\"#4b5563\" stroke-width=\"1.5\"/>");
        svg.append("<line x1=\"").append(LEFT).append("\" y1=\"").append(TOP + plotH)
                .append("\" x2=\"").append(LEFT + plotW).append("\" y2=\"").append(TOP + plotH)
                .append("\" stroke=\"#4b5563\" stroke-width=\"1.5\"/>");

        if (categories == 0 || seriesList.isEmpty()) {
            appendCenterMessage(svg, width, height, "No data");
        } else {
            double groupW = plotW / (double) categories;
            double gap = Math.max(1.0, groupW * 0.15);
            int n = seriesList.size();
            double barW = Math.max(1.0, (groupW - gap) / n);
            double zeroY = mapY(0, yMin, yMax, plotH);
            for (int c = 0; c < categories; c++) {
                for (int s = 0; s < n; s++) {
                    ChartSeries series = seriesList.get(s);
                    if (c >= series.size()) {
                        continue;
                    }
                    double value = series.getData(c);
                    if (!Double.isFinite(value)) {
                        continue;
                    }
                    double valueY = mapY(value, yMin, yMax, plotH);
                    double rectY = Math.min(zeroY, valueY);
                    double rectH = Math.max(0.0, Math.abs(valueY - zeroY));
                    double x = LEFT + c * groupW + gap / 2 + s * barW;
                    svg.append("<rect x=\"").append(Svg.num(x)).append("\" y=\"").append(Svg.num(rectY))
                            .append("\" width=\"").append(Svg.num(barW - 1))
                            .append("\" height=\"").append(Svg.num(rectH))
                            .append("\" rx=\"1\" fill=\"").append(ChartColors.getColor(s)).append("\"/>");
                }
                ChartSeries labelSeries = seriesWithIndex(c);
                String label = Svg.esc(labelSeries.getLabel(c));
                double cx = LEFT + c * groupW + groupW / 2;
                svg.append("<text x=\"").append(Svg.num(cx)).append("\" y=\"").append(TOP + plotH + 20)
                        .append("\" text-anchor=\"middle\" font-size=\"11\" fill=\"#4b5563\">")
                        .append(label).append("</text>");
            }
        }

        appendAxisLabels(svg, width, height, plotH);
        appendLegend(svg, width, height, seriesList);
        svg.append("</g></svg>\n");
        return svg.toString();
    }

    private void appendOpen(StringBuilder svg, int width, int height) {
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ").append(width)
                .append(' ').append(height).append("\" width=\"").append(width)
                .append("\" height=\"").append(height).append("\" role=\"img\" aria-label=\"")
                .append(Svg.esc(getTitle())).append("\">");
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>");
        svg.append("<text x=\"").append(LEFT).append("\" y=\"28\" font-size=\"17\" font-weight=\"600\" fill=\"#111827\">")
                .append(Svg.esc(getTitle())).append("</text>");
        svg.append("<g font-family=\"-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'PingFang SC','Microsoft YaHei',sans-serif\">");
    }

    private double mapY(double value, double yMin, double yMax, int plotH) {
        return TOP + plotH - (value - yMin) / (yMax - yMin) * plotH;
    }

    private void appendAxisLabels(StringBuilder svg, int width, int height, int plotH) {
        if (!xAxisLabel.isEmpty()) {
            svg.append("<text x=\"").append(LEFT + (width - LEFT - RIGHT) / 2.0).append("\" y=\"")
                    .append(height - 12).append("\" text-anchor=\"middle\" font-size=\"12\" fill=\"#374151\">")
                    .append(Svg.esc(xAxisLabel)).append("</text>");
        }
        if (!yAxisLabel.isEmpty()) {
            double cy = TOP + plotH / 2.0;
            svg.append("<text x=\"18\" y=\"").append(Svg.num(cy))
                    .append("\" transform=\"rotate(-90 18 ").append(Svg.num(cy))
                    .append(")\" text-anchor=\"middle\" font-size=\"12\" fill=\"#374151\">")
                    .append(Svg.esc(yAxisLabel)).append("</text>");
        }
    }

    private void appendCenterMessage(StringBuilder svg, int width, int height, String message) {
        svg.append("<text x=\"").append(width / 2.0).append("\" y=\"").append(height / 2.0)
                .append("\" text-anchor=\"middle\" font-size=\"14\" fill=\"#9ca3af\">")
                .append(Svg.esc(message)).append("</text>");
    }

    private void appendLegend(StringBuilder svg, int width, int height, List<ChartSeries> list) {
        if (list.size() <= 1) {
            return;
        }
        double x = width - RIGHT;
        int i = list.size() - 1;
        for (; i >= 0; i--) {
            String name = list.get(i).getName() == null ? "" : list.get(i).getName();
            double w = 20 + name.length() * 6.5;
            x -= w;
            svg.append("<rect x=\"").append(Svg.num(x)).append("\" y=\"17\" width=\"12\" height=\"12\" rx=\"2\" fill=\"")
                    .append(ChartColors.getColor(i)).append("\"/>");
            svg.append("<text x=\"").append(Svg.num(x + 16)).append("\" y=\"27\" font-size=\"11\" fill=\"#374151\">")
                    .append(Svg.esc(name)).append("</text>");
        }
    }

    private ChartSeries seriesWithIndex(int index) {
        for (ChartSeries series : seriesList) {
            if (index < series.size()) {
                return series;
            }
        }
        return seriesList.get(0);
    }

    private int maxSize() {
        int max = 0;
        for (ChartSeries series : seriesList) {
            max = Math.max(max, series.size());
        }
        return max;
    }

    private ChartSeries findSeries(String name) {
        for (ChartSeries series : seriesList) {
            if (series.getName().equals(name)) {
                return series;
            }
        }
        return null;
    }
}
