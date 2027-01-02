package com.zifang.util.visualization.chart;

final class HtmlPage {

    private static final String CSS = """
            *{box-sizing:border-box}
            body{margin:0;padding:24px;background:#0f172a;color:#e2e8f0;
                 font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"PingFang SC","Microsoft YaHei",sans-serif}
            .card{max-width:960px;margin:0 auto;background:#111827;border-radius:12px;padding:16px;
                  box-shadow:0 12px 32px rgba(0,0,0,.35)}
            svg{display:block;max-width:100%;height:auto}
            """;

    private HtmlPage() {
    }

    static String wrap(String title, String svg) {
        String safeTitle = Svg.esc(title == null ? "" : title);
        return "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"UTF-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>" + safeTitle + "</title>\n<style>\n" + CSS + "</style>\n</head>\n<body>\n"
                + "<main class=\"card\">\n" + svg + "\n</main>\n</body>\n</html>\n";
    }

    static String index(String itemsHtml) {
        return "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n<meta charset=\"UTF-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>z-util visualization</title>\n<style>\n" + CSS
                + "h1{font-size:20px;margin:8px 0 16px}a{color:#60a5fa;text-decoration:none}"
                + "a:hover{text-decoration:underline}li{margin:8px 0;line-height:1.6}"
                + ".muted{color:#94a3b8;font-size:14px}</style>\n</head>\n<body>\n"
                + "<main class=\"card\">\n<h1>z-util visualization</h1>\n"
                + (itemsHtml.isEmpty() ? "<p class=\"muted\">No charts registered.</p>"
                        : "<ul>\n" + itemsHtml + "</ul>\n")
                + "</main>\n</body>\n</html>\n";
    }
}
