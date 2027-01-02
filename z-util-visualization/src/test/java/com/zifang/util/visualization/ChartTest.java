package com.zifang.util.visualization;

import com.zifang.util.visualization.chart.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 图表相关类的单元测试（HTML/SVG 输出）
 */
class ChartTest {

    @Test
    void testChartColorsPaletteAndWrapAround() {
        assertNotNull(ChartColors.PALETTE);
        assertEquals(10, ChartColors.PALETTE.length);
        assertTrue(ChartColors.getColor(0).startsWith("#"));
        assertEquals(ChartColors.getColor(0), ChartColors.getColor(10));
        assertEquals(ChartColors.getColor(1), ChartColors.getColor(11));
        assertEquals(ChartColors.getColor(0), ChartColors.getColor(-10));
        assertNotNull(ChartColors.getColor(15));
    }

    @Test
    void testChartSeriesBasics() {
        ChartSeries series = new ChartSeries("TestSeries", Arrays.asList(1.0, 2.0, 3.0));
        assertEquals("TestSeries", series.getName());
        assertEquals(3, series.size());
        assertEquals(3.0, series.getMax());
        assertEquals(1.0, series.getMin());
        series.addData(4.5, "four");
        assertEquals(4.5, series.getData(3));
        assertEquals("four", series.getLabel(3));
        assertEquals("9", series.getLabel(9));
        List<Double> copy = series.getData();
        copy.clear();
        assertEquals(4, series.size());
        series.clear();
        assertEquals(0, series.size());
        assertEquals(0.0, series.getMin());
        assertEquals(0.0, series.getMax());
        assertThrows(IndexOutOfBoundsException.class, () -> series.getData(0));
        ChartSeries empty = new ChartSeries("e");
        assertTrue(empty.getData().isEmpty());
        assertTrue(empty.getLabels().isEmpty());
    }

    @Test
    void testChartBaseValidationAndHtmlEscaping() {
        BarChart chart = new BarChart("<T&B>", 400, 300);
        assertEquals("<T&B>", chart.getTitle());
        assertEquals(400, chart.getCanvasWidth());
        assertEquals(300, chart.getCanvasHeight());
        LineChart defaultSize = new LineChart(null);
        assertEquals("", defaultSize.getTitle());
        assertEquals(800, defaultSize.getCanvasWidth());
        assertEquals(600, defaultSize.getCanvasHeight());
        assertThrows(IllegalArgumentException.class, () -> new BarChart("t", 0, 10));
        assertThrows(IllegalArgumentException.class, () -> new BarChart("t", 10, -1));
        String svg = chart.toSvg();
        assertTrue(svg.startsWith("<svg "));
        assertTrue(svg.contains("&lt;T&amp;B&gt;"));
        String html = chart.toHtml();
        assertTrue(html.contains("<!DOCTYPE html>"));
        assertTrue(html.contains("<title>&lt;T&amp;B&gt;</title>"));
        assertTrue(html.contains(svg));
        assertEquals(html, chart.render());
        assertTrue(html.contains(" charset=\"UTF-8\""));
        Chart.pause(1);
    }

    @Test
    void testBarChartSvg() {
        BarChart chart = new BarChart("Sales", 600, 400);
        chart.setAxisLabels("Month", "Amount");
        ChartSeries s1 = new ChartSeries("A");
        s1.addData(10, "Jan");
        s1.addData(20, "Feb");
        ChartSeries s2 = new ChartSeries("B", Arrays.asList(5.0, 15.0));
        chart.addSeries(s1);
        chart.addSeries(s2);
        chart.addData("C", 7);
        String svg = chart.toSvg();
        assertTrue(svg.contains("Sales"));
        assertTrue(svg.contains("Month"));
        assertTrue(svg.contains("Amount"));
        assertTrue(svg.contains("Jan"));
        assertTrue(svg.contains("Feb"));
        assertTrue(svg.contains(ChartColors.getColor(0)));
        assertTrue(svg.contains(ChartColors.getColor(1)));
        assertTrue(svg.contains("<rect "));
        assertTrue(svg.contains("stroke=\"#e5e7eb\""));
        chart.clear();
        assertTrue(chart.toSvg().contains("No data"));
        BarChart empty = new BarChart("Empty");
        assertTrue(empty.toSvg().contains("No data"));
        BarChart negative = new BarChart("Neg");
        negative.addSeries("n", Arrays.asList(-5.0, 5.0));
        assertTrue(negative.toSvg().contains("<rect "));
    }

    @Test
    void testLineChartSvg() {
        LineChart chart = new LineChart("Trend", 600, 400);
        chart.setAxisLabels("Time", "Value");
        chart.addSeries("S1", Arrays.asList(1.0, 4.0, 2.0));
        chart.addSeries("S2", Arrays.asList(3.0, 2.0, 5.0));
        String svg = chart.toSvg();
        assertTrue(svg.contains("Trend"));
        assertTrue(svg.contains("Time"));
        assertTrue(svg.contains("Value"));
        assertTrue(svg.contains("<polyline "));
        assertTrue(svg.contains("<circle "));
        assertTrue(svg.contains("S1"));
        assertTrue(svg.contains("S2"));
        assertTrue(svg.contains(">0<"));
        assertTrue(svg.contains(">2<"));
        LineChart single = new LineChart("Single", 300, 200);
        single.addData("only", 5.0);
        assertTrue(single.toSvg().contains("<circle "));
        LineChart empty = new LineChart("Empty");
        assertTrue(empty.toSvg().contains("No data"));
    }

    @Test
    void testNetworkGraphSvg() {
        NetworkGraph graph = new NetworkGraph("Net", 600, 400);
        graph.addLayer(0, 3, "Input");
        graph.addLayer(1, 2, "Hidden");
        graph.addLayer(2, 1, "Output");
        graph.setLayerActivations(0, Arrays.asList(0.0, 0.5, 1.0));
        graph.setNodeRadius(15);
        String svg = graph.toSvg();
        assertTrue(svg.contains("Net"));
        assertTrue(svg.contains("Input"));
        assertTrue(svg.contains("Hidden"));
        assertTrue(svg.contains("Output"));
        assertTrue(svg.contains("<line "));
        assertTrue(svg.contains("<circle "));
        assertTrue(svg.contains("hsl(240,70%,50%)"));
        assertTrue(svg.contains("hsl(0,70%,50%)"));
        assertTrue(svg.contains("r=\"15\""));
        graph.clear();
        assertTrue(graph.toSvg().contains("No network data"));
        graph.addLayer(0, 1, "L0");
        graph.addLayer(1, 0, "L1");
        graph.setLayerActivations(0, null);
        assertTrue(graph.toSvg().contains("<circle "));
        assertThrows(IllegalArgumentException.class, () -> graph.addLayer(-1, 2, "x"));
        assertThrows(IllegalArgumentException.class, () -> graph.setNodeRadius(0));
        assertThrows(IllegalArgumentException.class, () -> graph.setLayerActivations(9, List.of()));
        NetworkGraph empty = new NetworkGraph("Empty");
        assertTrue(empty.toSvg().contains("No network data"));
        List<Double> act = new ArrayList<>();
        act.add(0.25);
        NetworkGraph copy = new NetworkGraph("Copy");
        copy.addLayer(1, "In");
        copy.setLayerActivations(0, act);
        act.clear();
        assertTrue(copy.toSvg().contains("0.25"));
    }
}
