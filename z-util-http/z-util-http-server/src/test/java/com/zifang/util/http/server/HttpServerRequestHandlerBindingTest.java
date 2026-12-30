package com.zifang.util.http.server;

import com.zifang.util.http.base.define.CookieValue;
import com.zifang.util.http.base.define.GetMapping;
import com.zifang.util.http.base.define.ModelAttribute;
import com.zifang.util.http.base.define.PatchMapping;
import com.zifang.util.http.base.define.PathVariable;
import com.zifang.util.http.base.define.PostMapping;
import com.zifang.util.http.base.define.RequestBody;
import com.zifang.util.http.base.define.RequestHeader;
import com.zifang.util.http.base.define.RequestMethod;
import com.zifang.util.http.base.define.RequestParam;
import com.zifang.util.http.base.define.RequestPart;
import com.zifang.util.http.base.define.RestController;
import com.zifang.util.http.base.pojo.HttpRequestBody;
import com.zifang.util.http.base.pojo.HttpRequestDefinition;
import com.zifang.util.http.base.pojo.HttpRequestHeader;
import com.zifang.util.http.base.pojo.HttpRequestLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 服务端参数绑定覆盖：PATCH / 路径变量 / header / cookie / part / modelattribute / POJO body / 类型转换。
 */
public class HttpServerRequestHandlerBindingTest {

    private final BindingController controller = new BindingController();
    private final HttpServerRequestHandler handler = new HttpServerRequestHandler(controller);

    private HttpRequestDefinition request(RequestMethod method, String url, Map<String, String> headers, String body) {
        HttpRequestDefinition def = new HttpRequestDefinition();
        HttpRequestLine line = new HttpRequestLine();
        line.setRequestMethod(method);
        line.setUrl(url);
        def.setHttpRequestLine(line);
        if (headers != null) {
            HttpRequestHeader hh = new HttpRequestHeader();
            hh.putAll(headers);
            def.setHttpRequestHeader(hh);
        }
        if (body != null) {
            HttpRequestBody rb = new HttpRequestBody();
            rb.setBody(body.getBytes(StandardCharsets.UTF_8));
            def.setHttpRequestBody(rb);
        }
        return def;
    }

    @Test
    public void patchMappingRoutesAndBindsPathAndJsonBody() {
        Object result = handler.handleRequest(request(RequestMethod.PATCH,
                "http://localhost:8080/api/items/42?debug=1", null, "{\"name\":\"apple\",\"qty\":3}"));
        assertEquals("42:apple:3", result);
    }

    @Test
    public void pathVariableIsParsedAndConverted() {
        Object result = handler.handleRequest(request(RequestMethod.GET,
                "http://localhost:8080/api/users/77?name=bob", null, null));
        assertEquals("77:bob", result);
    }

    @Test
    public void requestHeaderAndCookieValueBound() {
        HttpRequestHeader headers = new HttpRequestHeader();
        headers.put("x-token", "t-123");
        headers.put("Cookie", "theme=dark; sid=s-456");
        Object result = handler.handleRequest(request(RequestMethod.GET,
                "http://localhost:8080/api/auth", headers, null));
        assertEquals("t-123:s-456", result);
    }

    @Test
    public void requestPartBindsMultipartTextAndJsonParts() {
        String boundary = "----zTestBoundary";
        String body = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"name\"\r\n\r\n"
                + "alice\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"meta\"\r\n"
                + "Content-Type: application/json\r\n\r\n"
                + "{\"role\":\"admin\"}\r\n"
                + "--" + boundary + "--\r\n";
        HttpRequestHeader headers = new HttpRequestHeader();
        headers.put("Content-Type", "multipart/form-data; boundary=" + boundary);
        Object result = handler.handleRequest(request(RequestMethod.POST,
                "http://localhost:8080/api/upload", headers, body));
        assertEquals("alice:admin", result);
    }

    @Test
    public void modelAttributeBindsQueryAndFormToPojo() {
        Object fromQuery = handler.handleRequest(request(RequestMethod.GET,
                "http://localhost:8080/api/search?q=hello&page=2", null, null));
        assertEquals("hello:2", fromQuery);

        HttpRequestHeader headers = new HttpRequestHeader();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        Object fromForm = handler.handleRequest(request(RequestMethod.POST,
                "http://localhost:8080/api/search", headers, "q=world&page=5"));
        assertEquals("world:5", fromForm);
    }

    @Test
    public void unannotatedPojoBodyUsesJsonBinding() {
        Object result = handler.handleRequest(request(RequestMethod.POST,
                "http://localhost:8080/api/pojo", null, "{\"name\":\"pen\",\"qty\":10}"));
        assertEquals("pen:10", result);
    }

    @Test
    public void mapAndListBodyBinding() {
        Object mapResult = handler.handleRequest(request(RequestMethod.POST,
                "http://localhost:8080/api/map", null, "{\"k\":\"v\",\"n\":2}"));
        assertEquals("v", mapResult);

        Object listResult = handler.handleRequest(request(RequestMethod.POST,
                "http://localhost:8080/api/list", null, "[1,2,3]"));
        assertEquals(3, listResult);
    }

    @Test
    public void requestParamConvertsEnumBigDecimalListAndArray() {
        Object result = handler.handleRequest(request(RequestMethod.GET,
                "http://localhost:8080/api/typed?id=9&price=12.50&status=ACTIVE&tags=a,b,c&ids=1,2,3",
                null, null));
        assertEquals("9|12.50|ACTIVE|3|3", result);
    }

    @Test
    public void defaultStringParameterStillBindsRawBody() {
        Object result = handler.handleRequest(request(RequestMethod.POST,
                "http://localhost:8080/api/raw", null, "raw-body"));
        assertEquals("raw-body", result);
    }

    public enum Status {
        ACTIVE, DISABLED
    }

    public static class Item {
        private String name;
        private Integer qty;

        public Item() {
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Integer getQty() {
            return qty;
        }

        public void setQty(Integer qty) {
            this.qty = qty;
        }
    }

    public static class Meta {
        private String role;

        public Meta() {
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }
    }

    public static class SearchQuery {
        private String q;
        private Integer page;

        public SearchQuery() {
        }

        public String getQ() {
            return q;
        }

        public void setQ(String q) {
            this.q = q;
        }

        public Integer getPage() {
            return page;
        }

        public void setPage(Integer page) {
            this.page = page;
        }
    }

    @RestController("/api")
    public static class BindingController {

        @PatchMapping("/items/{id}")
        public String patch(@PathVariable("id") String id, @RequestBody Item item) {
            return id + ":" + item.getName() + ":" + item.getQty();
        }

        @GetMapping("/users/{id}")
        public String user(@PathVariable("id") long id, @RequestParam("name") String name) {
            return id + ":" + name;
        }

        @GetMapping("/auth")
        public String auth(@RequestHeader("X-Token") String token, @CookieValue("sid") String sid) {
            return token + ":" + sid;
        }

        @PostMapping("/upload")
        public String upload(@RequestPart("name") String name, @RequestPart("meta") Meta meta) {
            return name + ":" + meta.getRole();
        }

        @GetMapping("/search")
        public String searchGet(@ModelAttribute SearchQuery query) {
            return query.getQ() + ":" + query.getPage();
        }

        @PostMapping("/search")
        public String searchPost(@ModelAttribute SearchQuery query) {
            return query.getQ() + ":" + query.getPage();
        }

        @PostMapping("/pojo")
        public String pojo(Item item) {
            return item.getName() + ":" + item.getQty();
        }

        @PostMapping("/map")
        public String map(@RequestBody Map<String, Object> body) {
            return String.valueOf(body.get("k"));
        }

        @PostMapping("/list")
        public int list(@RequestBody List<Object> body) {
            return body.size();
        }

        @GetMapping("/typed")
        public String typed(@RequestParam("id") long id,
                            @RequestParam("price") BigDecimal price,
                            @RequestParam("status") Status status,
                            @RequestParam("tags") List<String> tags,
                            @RequestParam("ids") int[] ids) {
            assertEquals(Arrays.asList("a", "b", "c"), tags);
            return id + "|" + price.toPlainString() + "|" + status + "|" + tags.size() + "|" + ids.length;
        }

        @PostMapping("/raw")
        public String raw(String body) {
            return body;
        }
    }
}
