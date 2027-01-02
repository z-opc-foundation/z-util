package com.zifang.util.visualization.chart;

import java.util.ArrayList;
import java.util.List;

/**
 * 折线图组件（SVG 输出）
 * 用于可视化连续数据的变化趋势，支持多系列数据展示、坐标轴标签、图例和网格线
 */
public class LineChart extends Chart {

    private static final int LEFT = 64;
    private static final int RIGHT = 24;
    private static final int TOP = 64;
    private static final int BOTTOM = 56;
    private static final int TICKS = 5;

    private final List<ChartSeries> seriesList = new ArrayList<>();
    private String xAxisLabel = "X";
    private String yAxisLabel = "Y";

    public LineChart(String title, int width, int height) {
        super(title, width, height);
    }

    public LineChart(String title) {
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
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        boolean hasData = false;
        for (ChartSeries series : seriesList) {
            for (int i = 0; i < series.size(); i++) {
                double v = series.getData(i);
                if (!Double.isFinite(v)) {
                    continue;
                }
                min = Math.min(min, v);
                max = Math.max(max, v);
                hasData = true;
            }
        }
        double yMin = hasData ? min : 0;
        double yMax = hasData ? max : 1;
        if (yMin == yMax) {
            yMin -= 1;
            yMax += 1;
        }

        StringBuilder svg = new StringBuilder(2048);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ").append(width)
                .append(' ').append(height).append("\" width=\"").append(width)
                .append("\" height=\"").append(height).append("\" role=\"img\" aria-label=\"")
                .append(Svg.esc(getTitle())).append("\">");
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>");
        svg.append("<text x=\"").append(LEFT).append("\" y=\"28\" font-size=\"17\" font-weight=\"600\" fill=\"#111827\">")
                .append(Svg.esc(getTitle())).append("</text>");
        svg.append("<g font-family=\"-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'PingFang SC','Microsoft YaHei',sans-serif\">");

        for (int i = 0; i <= TICKS; i++) {
            double value = yMin + (yMax - yMin) * (TICKS - i) / TICKS;
            double y = TOP + plotH * i / (double) TICKS;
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

        if (categories > 0 && hasData) {
            for (int s = 0; s < seriesList.size(); s++) {
                ChartSeries series = seriesList.get(s);
                if (series.size() == 0) {
                    continue;
                }
                String color = ChartColors.getColor(s);
                StringBuilder points = new StringBuilder();
                for (int i = 0; i < series.size(); i++) {
                    double v = series.getData(i);
                    if (!Double.isFinite(v)) {
                        continue;
                    }
                    double x = pointX(i, categories, plotW);
                    double y = TOP + plotH - (v - yMin) / (yMax - yMin) * plotH;
                    if (points.length() > 0) {
                        points.append(' ');
                    }
                    points.append(Svg.num(x)).append(',').append(Svg.num(y));
                }
                if (points.length() > 0) {
                    svg.append("<polyline fill=\"none\" stroke=\"").append(color)
                            .append("\" stroke-width=\"2.5\" stroke-linejoin=\"round\" stroke-linecap=\"round\" points=\"")
                            .append(points).append("\"/>");
                }
                for (int i = 0; i < series.size(); i++) {
                    double v = series.getData(i);
                    if (!Double.isFinite(v)) {
                        continue;
                    }
                    double x = pointX(i, categories, plotW);
                    double y = TOP + plotH - (v - yMin) / (yMax - yMin) * plotH;
                    svg.append("<circle cx=\"").append(Svg.num(x)).append("\" cy=\"").append(Svg.num(y))
                            .append("\" r=\"3.5\" fill=\"#ffffff\" stroke=\"").append(color).append("\" stroke-width=\"2\"/>");
                }
            }
            ChartSeries labelSeries = seriesWithIndex(categories - 1);
            int step = Math.max(1, (int) Math.ceil(categories / 8.0));
            for (int i = 0; i < categories; i += step) {
                double x = pointX(i, categories, plotW);
                svg.append("<text x=\"").append(Svg.num(x)).append("\" y=\"").append(TOP + plotH + 20)
                        .append("\" text-anchor=\"middle\" font-size=\"11\" fill=\"#4b5563\">")
                        .append(Svg.esc(labelSeries.getLabel(i))).append("</text>");
            }
            if ((categories - 1) % step != 0) {
                int last = categories - 1;
                double x = pointX(last, categories, plotW);
                svg.append("<text x=\"").append(Svg.num(x)).append("\" y=\"").append(TOP + plotH + 20)
                        .append("\" text-anchor=\"middle\" font-size=\"11\" fill=\"#4b5563\">")
                        .append(Svg.esc(labelSeries.getLabel(last))).append("</text>");
            }
        } else {
            svg.append("<text x=\"").append(width / 2.0).append("\" y=\"").append(height / 2.0)
                    .append("\" text-anchor=\"middle\" font-size=\"14\" fill=\"#9ca3af\">No data</text>");
        }

        if (!xAxisLabel.isEmpty()) {
            svg.append("<text x=\"").append(LEFT + plotW / 2.0).append("\" y=\"").append(height - 12)
                    .append("\" text-anchor=\"middle\" font-size=\"12\" fill=\"#374151\">")
                    .append(Svg.esc(xAxisLabel)).append("</text>");
        }
        if (!yAxisLabel.isEmpty()) {
            double cy = TOP + plotH / 2.0;
            svg.append("<text x=\"18\" y=\"").append(Svg.num(cy))
                    .append("\" transform=\"rotate(-90 18 ").append(Svg.num(cy))
                    .append(")\" text-anchor=\"middle\" font-size=\"12\" fill=\"#374151\">")
                    .append(Svg.esc(yAxisLabel)).append("</text>");
        }

        if (seriesList.size() > 1) {
            double lx = width - RIGHT;
            for (int i = seriesList.size() - 1; i >= 0; i--) {
                String name = seriesList.get(i).getName() == null ? "" : seriesList.get(i).getName();
                double w = 20 + name.length() * 6.5;
                lx -= w;
                svg.append("<rect x=\"").append(Svg.num(lx)).append("\" y=\"17\" width=\"12\" height=\"12\" rx=\"2\" fill=\"")
                        .append(ChartColors.getColor(i)).append("\"/>");
                svg.append("<text x=\"").append(Svg.num(lx + 16)).append("\" y=\"27\" font-size=\"11\" fill=\"#374151\">")
                        .append(Svg.esc(name)).append("</text>");
            }
        }
        svg.append("</g></svg>\n");
        return svg.toString();
    }

    private double pointX(int index, int categories, int plotW) {
        if (categories == 1) {
            return LEFT + plotW / 2.0;
        }
        return LEFT + plotW * index / (double) (categories - 1);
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
