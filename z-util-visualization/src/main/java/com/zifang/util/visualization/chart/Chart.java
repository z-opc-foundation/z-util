package com.zifang.util.visualization.chart;

/**
 * 纯 HTML/SVG 图表基类：不依赖 Swing/AWT，可直接嵌入网页或经
 * {@link com.zifang.util.visualization.server.VisualizationServer} 通过 HTTP 提供渲染。
 */
public abstract class Chart {

    private final String title;
    private final int width;
    private final int height;

    protected Chart(String title, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("chart size must be positive: " + width + "x" + height);
        }
        this.title = title == null ? "" : title;
        this.width = width;
        this.height = height;
    }

    protected Chart(String title) {
        this(title, 800, 600);
    }

    public String getTitle() {
        return title;
    }

    public int getCanvasWidth() {
        return width;
    }

    public int getCanvasHeight() {
        return height;
    }

    /**
     * 渲染纯 SVG 文本（不含 HTML 外壳）。
     */
    public abstract String toSvg();

    /**
     * 渲染完整 HTML 页面。
     */
    public synchronized String toHtml() {
        return HtmlPage.wrap(title, toSvg());
    }

    /**
     * 兼容旧调用：返回当前 HTML 页面。
     */
    public String render() {
        return toHtml();
    }

    public static void pause(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
