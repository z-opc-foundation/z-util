package com.zifang.util.zlang;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Zlang 原生 SQL 语法融合：业务代码与 SELECT/INSERT/UPDATE/DELETE 同脚本混写，
 * SQL 表取脚本同名 list 变量，DML 回写原表，错误带行号。
 *
 * @author zifang
 */
public class ZLangNativeSqlTest {

    private static final String SALES = "sales = [\n"
            + "  {id: 1, region: \"华东\", city: \"杭州\", amount: 120, qty: 3, tag: \"a\"},\n"
            + "  {id: 2, region: \"华东\", city: \"上海\", amount: 80, qty: 2, tag: \"a\"},\n"
            + "  {id: 3, region: \"华南\", city: \"深圳\", amount: 300, qty: 5, tag: \"b\"},\n"
            + "  {id: 4, region: \"华北\", city: \"北京\", amount: 50, qty: 1, tag: \"a\"}\n"
            + "]\n";

    private static final String EMPLOYEES = "emps = [\n"
            + "  {id: 1, name: \"alice\", dept: \"eng\", salary: 100, tag: \"x\", active: true},\n"
            + "  {id: 2, name: \"bob\", dept: \"eng\", salary: 200, tag: \"y\", active: true},\n"
            + "  {id: 3, name: \"carol\", dept: \"sales\", salary: 150, tag: \"x\", active: false},\n"
            + "  {id: 4, name: \"dave\", dept: \"sales\", salary: 300, tag: \"z\", active: true},\n"
            + "  {id: 5, name: \"eve\", dept: \"hr\", salary: 120, tag: \"x\", active: true}\n"
            + "]\n"
            + "nullable = [\n"
            + "  {id: 1, v: \"a\", n: 1},\n"
            + "  {id: 2, v: null, n: 2},\n"
            + "  {id: 3, v: \"c\", n: null}\n"
            + "]\n";

    private static final String USERS = "users = [\n"
            + "  {id: 1, name: \"u1\", dept_id: 10},\n"
            + "  {id: 2, name: \"u2\", dept_id: 20},\n"
            + "  {id: 3, name: \"u3\", dept_id: 99}\n"
            + "]\n";

    private static final String DEPTS = "depts = [\n"
            + "  {id: 10, dname: \"eng\"},\n"
            + "  {id: 20, dname: \"sales\"},\n"
            + "  {id: 30, dname: \"hr\"}\n"
            + "]\n";

    private static final String ORDERS = "orders = [\n"
            + "  {id: 1, user_id: 1, product: \"mouse\", amount: 20},\n"
            + "  {id: 2, user_id: 1, product: \"keyboard\", amount: 50},\n"
            + "  {id: 3, user_id: 2, product: \"monitor\", amount: 200}\n"
            + "]\n";

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Object value) {
        return (List<Map<String, Object>>) value;
    }

    private static int num(Object value) {
        return ((Number) value).intValue();
    }

    // ---------------------------------------------------------------- 基础与混写

    @Test
    public void nativeSelectOverScriptTable() {
        Object out = ZLang.create().eval(SALES
                + "top = SELECT region, SUM(amount) AS total FROM sales GROUP BY region ORDER BY total DESC LIMIT 1\n"
                + "top");
        List<Map<String, Object>> rows = rows(out);
        assertEquals(1, rows.size());
        assertEquals("华南", rows.get(0).get("region"));
        assertEquals(300, num(rows.get(0).get("total")));
    }

    @Test
    public void businessCodeAndSqlInterleaveInSameScript() {
        Object out = ZLang.create().eval(SALES
                + "threshold = 90\n"
                + "rows = SELECT region, city, amount FROM sales ORDER BY amount DESC\n"
                + "big = filter(rows, r -> r.amount >= threshold)\n"
                + "total = 0\n"
                + "for (r in big) {\n"
                + "  total += r.amount\n"
                + "}\n"
                + "nameOf = city -> \"city:\" + city\n"
                + "map(big, r -> nameOf(r.city) + \"=\" + (r.amount * 2))\n"
                + "[total, big[0].city]");
        List<?> result = (List<?>) out;
        assertEquals(420, num(result.get(0)));
        assertEquals("深圳", result.get(1));
    }

    @Test
    public void sqlInsideBranchLoopAndFunctionWithTableParameter() {
        Object out = ZLang.create().eval(SALES
                + "fn sumByRegion(tbl, reg) {\n"
                + "  r = SELECT SUM(amount) AS total FROM tbl WHERE region = '华东'\n"
                + "  return r[0].total\n"
                + "}\n"
                + "fn countRows(tbl) {\n"
                + "  r = SELECT COUNT(*) AS c FROM tbl\n"
                + "  return r[0].c\n"
                + "}\n"
                + "checkValue = true\n"
                + "if (checkValue) {\n"
                + "  east = sumByRegion(sales, \"华东\")\n"
                + "} else {\n"
                + "  east = -1\n"
                + "}\n"
                + "loop = 0\n"
                + "while (loop < 2) {\n"
                + "  loop += 1\n"
                + "}\n"
                + "[east, countRows(sales), loop]");
        List<?> result = (List<?>) out;
        assertEquals(200, num(result.get(0)));
        assertEquals(4, num(result.get(1)));
        assertEquals(2, num(result.get(2)));
    }

    @Test
    public void sqlWorksWithCapsDeclarationAndBoundJavaTable() {
        List<Map<String, Object>> bound = new ArrayList<>();
        Map<String, Object> r1 = new LinkedHashMap<>();
        r1.put("id", 1);
        r1.put("v", 10);
        Map<String, Object> r2 = new LinkedHashMap<>();
        r2.put("id", 2);
        r2.put("v", 20);
        bound.add(r1);
        bound.add(r2);
        Object out = ZLang.create().bind("ext", bound).eval("caps []\n"
                + "rows = SELECT SUM(v) AS total FROM ext\n"
                + "rows[0].total");
        assertEquals(30, num(out));
    }

    @Test
    public void multilineSqlFormatting() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "rows = SELECT dept,\n"
                + "  SUM(salary) AS total,\n"
                + "  COUNT(*) AS cnt\n"
                + "FROM emps\n"
                + "WHERE active = true\n"
                + "GROUP BY dept\n"
                + "HAVING SUM(salary) >= 300\n"
                + "ORDER BY total DESC, dept DESC\n"
                + "LIMIT 2\n"
                + "rows");
        List<Map<String, Object>> rows = rows(out);
        assertEquals(2, rows.size());
        assertEquals("sales", rows.get(0).get("dept"));
        assertEquals(300, num(rows.get(0).get("total")));
        assertEquals("eng", rows.get(1).get("dept"));
        assertEquals(300, num(rows.get(1).get("total")));
    }

    // ---------------------------------------------------------------- SELECT 语法矩阵

    @Test
    public void projectionsAliasesWildcardsAndDistinct() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "d = SELECT DISTINCT dept FROM emps ORDER BY dept ASC\n"
                + "p = SELECT name AS n, salary * 2 AS doubled, e.id FROM emps e WHERE e.dept = 'eng' ORDER BY e.salary DESC\n"
                + "all = SELECT e.* FROM emps e WHERE e.id = 1\n"
                + "[d, p, all]");
        List<?> result = (List<?>) out;
        List<Map<String, Object>> d = rows(result.get(0));
        assertEquals(3, d.size());
        assertEquals("eng", d.get(0).get("dept"));
        assertEquals("hr", d.get(1).get("dept"));
        assertEquals("sales", d.get(2).get("dept"));
        List<Map<String, Object>> p = rows(result.get(1));
        assertEquals(2, p.size());
        assertEquals("bob", p.get(0).get("n"));
        assertEquals(400, num(p.get(0).get("doubled")));
        assertEquals(2, num(p.get(0).get("id")));
        assertEquals("alice", p.get(1).get("n"));
        List<Map<String, Object>> all = rows(result.get(2));
        assertEquals(1, all.size());
        assertEquals("alice", all.get(0).get("name"));
        assertEquals(6, all.get(0).size());
    }

    @Test
    public void whereComparisonsLogicalNullAndLike() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "r1 = SELECT id FROM emps WHERE salary = 200\n"
                + "r2 = SELECT id FROM emps WHERE salary == 200\n"
                + "r3 = SELECT id FROM emps WHERE salary != 200 AND dept = 'eng'\n"
                + "r4 = SELECT id FROM emps WHERE salary <> 200 AND dept = 'eng'\n"
                + "r5 = SELECT id FROM emps WHERE salary >= 150 AND salary <= 200 ORDER BY id\n"
                + "r6 = SELECT id FROM emps WHERE salary < 150 OR dept = 'hr' ORDER BY id\n"
                + "r7 = SELECT id FROM emps WHERE NOT (dept = 'eng') ORDER BY id\n"
                + "r8 = SELECT id FROM emps WHERE (dept = 'eng' OR dept = 'hr') AND NOT active = false ORDER BY id\n"
                + "r9 = SELECT id FROM emps WHERE salary BETWEEN 120 AND 200 ORDER BY id\n"
                + "r10 = SELECT id FROM nullable WHERE v IS NULL\n"
                + "r11 = SELECT id FROM nullable WHERE v IS NOT NULL ORDER BY id\n"
                + "r12 = SELECT id FROM nullable WHERE n IS NOT NULL AND v IS NOT NULL ORDER BY id\n"
                + "r13 = SELECT name FROM emps WHERE name LIKE 'a%' ORDER BY id\n"
                + "r14 = SELECT name FROM emps WHERE name LIKE '_ob'\n"
                + "[r1, r2, r3, r4, r5, r6, r7, r8, r9, r10, r11, r12, r13, r14]");
        List<?> result = (List<?>) out;
        assertEquals(List.of(2), ids(result.get(0)));
        assertEquals(List.of(2), ids(result.get(1)));
        assertEquals(List.of(1), ids(result.get(2)));
        assertEquals(List.of(1), ids(result.get(3)));
        assertEquals(List.of(2, 3), ids(result.get(4)));
        assertEquals(List.of(1, 5), ids(result.get(5)));
        assertEquals(List.of(3, 4, 5), ids(result.get(6)));
        assertEquals(List.of(1, 2, 5), ids(result.get(7)));
        assertEquals(List.of(2, 3, 5), ids(result.get(8)));
        assertEquals(List.of(2), ids(result.get(9)));
        assertEquals(List.of(1, 3), ids(result.get(10)));
        assertEquals(List.of(1), ids(result.get(11)));
        assertEquals("alice", rows(result.get(12)).get(0).get("name"));
        assertEquals("bob", rows(result.get(13)).get(0).get("name"));
    }

    private static List<Integer> ids(Object value) {
        List<Integer> out = new ArrayList<>();
        for (Map<String, Object> row : rows(value)) {
            out.add(num(row.get("id")));
        }
        return out;
    }

    @Test
    public void inAndSubqueryAndNotIn() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "a = SELECT id FROM emps WHERE dept IN ('eng', 'sales') ORDER BY id\n"
                + "b = SELECT id FROM emps WHERE id NOT IN (1, 3) ORDER BY id\n"
                + "c = SELECT name FROM emps WHERE dept IN (SELECT dept FROM emps WHERE salary > 250) ORDER BY id\n"
                + "d = SELECT name FROM emps WHERE id NOT IN (SELECT id FROM emps WHERE dept = 'eng') ORDER BY id\n"
                + "[a, b, c, d]");
        List<?> result = (List<?>) out;
        assertEquals(List.of(1, 2, 3, 4), ids(result.get(0)));
        assertEquals(List.of(2, 4, 5), ids(result.get(1)));
        List<Map<String, Object>> c = rows(result.get(2));
        assertEquals(2, c.size());
        assertEquals("carol", c.get(0).get("name"));
        assertEquals("dave", c.get(1).get("name"));
        List<Map<String, Object>> d = rows(result.get(3));
        assertEquals(3, d.size());
        assertEquals("carol", d.get(0).get("name"));
        assertEquals("dave", d.get(1).get("name"));
        assertEquals("eve", d.get(2).get("name"));
    }

    @Test
    public void groupByHavingAggregatesDistinctAndOrdering() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "g = SELECT dept, COUNT(*) AS cnt, COUNT(DISTINCT tag) AS uniq, SUM(salary) AS total, "
                + "AVG(salary) AS avg_s, MAX(salary) AS mx, MIN(salary) AS mn "
                + "FROM emps GROUP BY dept HAVING SUM(salary) > 150 ORDER BY total DESC, dept ASC\n"
                + "g");
        List<Map<String, Object>> g = rows(out);
        assertEquals(2, g.size());
        Map<String, Object> sales = g.get(0);
        assertEquals("sales", sales.get("dept"));
        assertEquals(2, num(sales.get("cnt")));
        assertEquals(2, num(sales.get("uniq")));
        assertEquals(450, num(sales.get("total")));
        assertEquals(225.0, ((Number) sales.get("avg_s")).doubleValue(), 1e-9);
        assertEquals(300, num(sales.get("mx")));
        assertEquals(150, num(sales.get("mn")));
        Map<String, Object> eng = g.get(1);
        assertEquals("eng", eng.get("dept"));
        assertEquals(2, num(eng.get("cnt")));
        assertEquals(2, num(eng.get("uniq")));
        assertEquals(300, num(eng.get("total")));
        assertEquals(150.0, ((Number) eng.get("avg_s")).doubleValue(), 1e-9);
        assertEquals(200, num(eng.get("mx")));
        assertEquals(100, num(eng.get("mn")));

        Object hr = ZLang.create().eval(EMPLOYEES
                + "SELECT dept, SUM(salary) AS total FROM emps GROUP BY dept HAVING dept = 'hr'");
        List<Map<String, Object>> h = rows(hr);
        assertEquals(1, h.size());
        assertEquals(120, num(h.get(0).get("total")));
    }

    @Test
    public void limitAndOffsetForms() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "a = SELECT id FROM emps ORDER BY id LIMIT 2\n"
                + "b = SELECT id FROM emps ORDER BY id LIMIT 2 OFFSET 2\n"
                + "c = SELECT id FROM emps ORDER BY id OFFSET 3\n"
                + "d = SELECT id FROM emps ORDER BY id DESC LIMIT 1 OFFSET 1\n"
                + "[a, b, c, d]");
        List<?> result = (List<?>) out;
        assertEquals(List.of(1, 2), ids(result.get(0)));
        assertEquals(List.of(3, 4), ids(result.get(1)));
        assertEquals(List.of(4, 5), ids(result.get(2)));
        assertEquals(List.of(4), ids(result.get(3)));
    }

    @Test
    public void joinsAndSubqueryFrom() {
        Object out = ZLang.create().eval(USERS + DEPTS + ORDERS
                + "inner = SELECT u.name, d.dname FROM users u INNER JOIN depts d ON u.dept_id = d.id ORDER BY u.id\n"
                + "left = SELECT u.name, d.dname FROM users u LEFT JOIN depts d ON u.dept_id = d.id ORDER BY u.id\n"
                + "right = SELECT u.name, d.dname FROM users u RIGHT JOIN depts d ON u.dept_id = d.id ORDER BY d.id\n"
                + "full = SELECT u.name, d.dname FROM users u FULL JOIN depts d ON u.dept_id = d.id ORDER BY d.id\n"
                + "cross = SELECT u.name, d.dname FROM users u CROSS JOIN depts d ORDER BY u.id, d.id\n"
                + "plainJoin = SELECT u.name, o.product FROM users u JOIN orders o ON u.id = o.user_id ORDER BY o.id\n"
                + "derived = SELECT x.name FROM (SELECT name FROM users WHERE id <= 2) x ORDER BY x.name\n"
                + "joinSub = SELECT u.name, o.product FROM users u JOIN (SELECT user_id, product FROM orders WHERE amount > 30) o ON u.id = o.user_id\n"
                + "[inner, left, right, full, cross, plainJoin, derived, joinSub]");
        List<?> result = (List<?>) out;
        assertEquals(2, rows(result.get(0)).size());
        List<Map<String, Object>> left = rows(result.get(1));
        assertEquals(3, left.size());
        assertEquals("u3", left.get(2).get("name"));
        assertNull(left.get(2).get("dname"));
        List<Map<String, Object>> right = rows(result.get(2));
        assertEquals(3, right.size());
        assertNull(right.get(2).get("name"));
        assertEquals("hr", right.get(2).get("dname"));
        assertEquals(4, rows(result.get(3)).size());
        assertEquals(9, rows(result.get(4)).size());
        List<Map<String, Object>> plainJoin = rows(result.get(5));
        assertEquals(3, plainJoin.size());
        assertEquals("mouse", plainJoin.get(0).get("product"));
        List<Map<String, Object>> derived = rows(result.get(6));
        assertEquals(2, derived.size());
        assertEquals("u1", derived.get(0).get("name"));
        List<Map<String, Object>> joinSub = rows(result.get(7));
        assertEquals(2, joinSub.size());
        assertEquals("keyboard", joinSub.get(0).get("product"));
    }

    @Test
    public void unionAndUnionAll() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "a = SELECT id FROM emps WHERE id = 1 UNION SELECT id FROM emps WHERE id = 2 ORDER BY id DESC\n"
                + "b = SELECT id FROM emps WHERE id = 1 UNION ALL SELECT id FROM emps WHERE id = 1\n"
                + "c = SELECT id FROM emps WHERE id = 1 UNION DISTINCT SELECT id FROM emps WHERE id = 1\n"
                + "[a, b, c]");
        List<?> result = (List<?>) out;
        assertEquals(List.of(2, 1), ids(result.get(0)));
        assertEquals(2, rows(result.get(1)).size());
        assertEquals(1, rows(result.get(2)).size());
    }

    @Test
    public void caseCastAndBuiltinFunctions() {
        Object out = ZLang.create().eval(EMPLOYEES
                + "tier = SELECT name, CASE WHEN salary >= 250 THEN 'BIG' WHEN salary >= 150 THEN 'MID' ELSE 'SMALL' END AS t FROM emps ORDER BY id\n"
                + "simple = SELECT name, CASE dept WHEN 'eng' THEN 'E' WHEN 'hr' THEN 'H' ELSE 'S' END AS d FROM emps ORDER BY id\n"
                + "cast = SELECT CAST(salary AS DOUBLE) AS d, CAST('12' AS INT) AS i FROM emps WHERE id = 1\n"
                + "fnc = SELECT UPPER(name) AS up, LOWER(name) AS lo, LENGTH(name) AS len, CONCAT(name, '-', dept) AS c, "
                + "ABS(-salary) AS ab, ROUND(salary / 3.0, 1) AS rd, COALESCE(v, 'none') AS vv "
                + "FROM emps CROSS JOIN nullable WHERE emps.id = 1 AND nullable.id = 2\n"
                + "agg = SELECT dept, GROUP_CONCAT(name) AS names, GROUP_CONCAT(name SEPARATOR ' | ') AS joined "
                + "FROM emps GROUP BY dept ORDER BY dept\n"
                + "aggd = SELECT GROUP_CONCAT(DISTINCT tag) AS tags FROM emps\n"
                + "[tier, simple, cast, fnc, agg, aggd]");
        List<?> result = (List<?>) out;
        List<Map<String, Object>> tier = rows(result.get(0));
        assertEquals("SMALL", tier.get(0).get("t"));
        assertEquals("BIG", tier.get(3).get("t"));
        assertEquals("MID", tier.get(2).get("t"));
        List<Map<String, Object>> simple = rows(result.get(1));
        assertEquals("E", simple.get(0).get("d"));
        assertEquals("S", simple.get(2).get("d"));
        assertEquals("H", simple.get(4).get("d"));
        List<Map<String, Object>> cast = rows(result.get(2));
        assertEquals(100.0, ((Number) cast.get(0).get("d")).doubleValue(), 1e-9);
        assertEquals(12, num(cast.get(0).get("i")));
        List<Map<String, Object>> fnc = rows(result.get(3));
        assertEquals("ALICE", fnc.get(0).get("up"));
        assertEquals("alice", fnc.get(0).get("lo"));
        assertEquals(5, num(fnc.get(0).get("len")));
        assertEquals("alice-eng", fnc.get(0).get("c"));
        assertEquals(100, num(fnc.get(0).get("ab")));
        assertEquals(33.3, ((Number) fnc.get(0).get("rd")).doubleValue(), 1e-9);
        assertEquals("none", fnc.get(0).get("vv"));
        List<Map<String, Object>> agg = rows(result.get(4));
        assertEquals(3, agg.size());
        assertEquals("alice,bob", agg.get(0).get("names"));
        assertEquals("alice | bob", agg.get(0).get("joined"));
        assertEquals("x,y,z", rows(result.get(5)).get(0).get("tags"));
    }

    @Test
    public void datesIntervalsCaseInsensitiveKeywordsAndScientificNumbers() {
        Object out = ZLang.create().eval("events = [\n"
                + "  {id: 1, name: \"kickoff\", ts: '2026-08-10 00:00:00', amount: 500},\n"
                + "  {id: 2, name: \"demo\", ts: '2026-08-12 00:00:00', amount: 50.5e1}\n"
                + "]\n"
                + "d = select id, DATE_ADD(ts, INTERVAL -1 DAY) as prev, DATE_SUB(ts, INTERVAL 1 DAY) as prev2 from events where id = 1\n"
                + "sci = SELECT amount FROM events WHERE id = 2\n"
                + "lower = select id from events where name like 'k%' and amount > 1e2 order by id desc\n"
                + "[d, sci, lower]");
        List<?> result = (List<?>) out;
        assertEquals(1, rows(result.get(0)).size());
        assertTrue(rows(result.get(0)).get(0).get("prev").toString().startsWith("2026-08-09"));
        assertEquals(505.0, ((Number) rows(result.get(1)).get(0).get("amount")).doubleValue(), 1e-9);
        assertEquals(List.of(1), ids(result.get(2)));
    }

    @Test
    public void windowFunctionsWithOverPartitionAndOrder() {
        Object out = ZLang.create().eval(SALES
                + "rows = SELECT city, region, amount, SUM(amount) OVER (PARTITION BY region) AS region_total, "
                + "ROW_NUMBER() OVER (PARTITION BY region ORDER BY amount DESC) AS rn "
                + "FROM sales ORDER BY region, amount DESC\n"
                + "rows");
        List<Map<String, Object>> rows = rows(out);
        assertEquals(4, rows.size());
        assertEquals("华东", rows.get(0).get("region"));
        assertEquals("杭州", rows.get(0).get("city"));
        assertEquals(200, num(rows.get(0).get("region_total")));
        assertEquals(1, num(rows.get(0).get("rn")));
        assertEquals("上海", rows.get(1).get("city"));
        assertEquals(2, num(rows.get(1).get("rn")));
        assertEquals("华北", rows.get(2).get("region"));
        assertEquals(50, num(rows.get(2).get("region_total")));
        assertEquals(1, num(rows.get(2).get("rn")));
        assertEquals("华南", rows.get(3).get("region"));
        assertEquals(1, num(rows.get(3).get("rn")));
    }

    // ---------------------------------------------------------------- DML 回写

    @Test
    public void insertUpdatesOriginalScriptListInPlace() {
        Object out = ZLang.create().eval(SALES
                + "n1 = INSERT INTO sales (id, region, city, amount, qty, tag) VALUES (5, '西南', '成都', 75, 2, 'c')\n"
                + "n2 = INSERT sales VALUES (6, '西南', '重庆', 60, 1, 'c'), (7, '东北', '沈阳', 90, 3, 'd')\n"
                + "after = len(sales)\n"
                + "first = sales[0]\n"
                + "last = sales[6]\n"
                + "[n1, n2, after, first, last]");
        List<?> result = (List<?>) out;
        assertEquals(1, num(result.get(0)));
        assertEquals(2, num(result.get(1)));
        assertEquals(7, num(result.get(2)));
        Map<?, ?> first = (Map<?, ?>) result.get(3);
        assertEquals("杭州", first.get("city"));
        Map<?, ?> last = (Map<?, ?>) result.get(4);
        assertEquals("沈阳", last.get("city"));
        assertEquals(90, num(last.get("amount")));
    }

    @Test
    public void updateWithExpressionsAndDeleteWriteBack() {
        Object out = ZLang.create().eval(SALES
                + "u1 = UPDATE sales SET amount = amount + 10, qty = qty * 2 WHERE region = '华东'\n"
                + "afterUpdate = sales[0]\n"
                + "u2 = UPDATE sales s SET s.tag = 'vip' WHERE s.amount >= 300\n"
                + "d1 = DELETE FROM sales WHERE amount < 100\n"
                + "d2 = DELETE FROM sales\n"
                + "[u1, afterUpdate, u2, d1, d2, sales]");
        List<?> result = (List<?>) out;
        assertEquals(2, num(result.get(0)));
        Map<?, ?> hz = (Map<?, ?>) result.get(1);
        assertEquals(130, num(hz.get("amount")));
        assertEquals(6, num(hz.get("qty")));
        assertEquals(1, num(result.get(2)));
        assertEquals(2, num(result.get(3)));
        assertEquals(2, num(result.get(4)));
        assertEquals(0, ((List<?>) result.get(5)).size());
    }

    @Test
    public void dmlOnFunctionParameterTableMutatesCallerList() {
        Object out = ZLang.create().eval(SALES
                + "fn addAndCount(tbl) {\n"
                + "  INSERT INTO tbl VALUES (5, '西南', '成都', 75, 2, 'c')\n"
                + "  UPDATE tbl SET amount = amount + 5 WHERE id = 5\n"
                + "  r = SELECT amount FROM tbl WHERE id = 5\n"
                + "  return r[0].amount\n"
                + "}\n"
                + "v = addAndCount(sales)\n"
                + "[v, len(sales), sales[4].amount]");
        List<?> result = (List<?>) out;
        assertEquals(80, num(result.get(0)));
        assertEquals(5, num(result.get(1)));
        assertEquals(80, num(result.get(2)));
    }

    // ---------------------------------------------------------------- 错误处理与兼容

    @Test
    public void missingTableErrorCarriesLineAndMessage() {
        ZLangException e = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "x = 1\nrows = SELECT * FROM missing\n"));
        assertEquals(2, e.line());
        assertTrue(e.getMessage().contains("SQL 表不存在: missing"), e.getMessage());
    }

    @Test
    public void invalidTableShapeAndRuntimeSqlErrorsCarryLine() {
        ZLangException notList = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "t = 1\nrows = SELECT * FROM t\n"));
        assertEquals(2, notList.line());
        assertTrue(notList.getMessage().contains("必须是行数组"), notList.getMessage());

        ZLangException notRow = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "t = [1, 2]\nrows = SELECT * FROM t\n"));
        assertEquals(2, notRow.line());
        assertTrue(notRow.getMessage().contains("不是对象"), notRow.getMessage());

        ZLangException sqlErr = assertThrows(ZLangException.class, () -> ZLang.create().eval(
                "items = [{id: 1}]\n"
                        + "n = INSERT INTO items VALUES (1, 2)\n"));
        assertEquals(2, sqlErr.line());
        assertTrue(sqlErr.getMessage().contains("SQL 执行失败"), sqlErr.getMessage());
    }

    @Test
    public void sqlErrorsCatchableByScriptTryCatch() {
        Object out = ZLang.create().eval("msg = \"\"\n"
                + "try {\n"
                + "  rows = SELECT * FROM nope\n"
                + "} catch (e) {\n"
                + "  msg = \"caught\"\n"
                + "}\n"
                + "msg");
        assertEquals("caught", out);
    }

    @Test
    public void sqlSoftKeywordsRemainUsableAsZlangIdentifiersAndMethods() {
        Object out = ZLang.create().eval(SALES
                + "select = 1\n"
                + "where = 2\n"
                + "order = 3\n"
                + "limit = 4\n"
                + "group = 5\n"
                + "set = 6\n"
                + "update = 7\n"
                + "delete = 8\n"
                + "insert = 9\n"
                + "values = 10\n"
                + "offset = 11\n"
                + "having = 12\n"
                + "join = 13\n"
                + "left = 14\n"
                + "on = 15\n"
                + "by = 16\n"
                + "end = 17\n"
                + "fn pick(select, where) {\n"
                + "  return select + where\n"
                + "}\n"
                + "m = {left: 1, right: 2, update: 3}\n"
                + "chained = sales.where(r -> r.amount >= 100).order(\"amount desc\").limit(2).select([\"city\", \"amount\"])\n"
                + "[pick(select, where), m.update, len(chained), chained[0].city, order + limit + group + set]");
        List<?> result = (List<?>) out;
        assertEquals(3, num(result.get(0)));
        assertEquals(3, num(result.get(1)));
        assertEquals(2, num(result.get(2)));
        assertEquals("深圳", result.get(3));
        assertEquals(18, num(result.get(4)));

        Object neq = ZLang.create().eval("a = 1 <> 2\nb = 1 != 2\n[a, b]");
        List<?> neqResult = (List<?>) neq;
        assertEquals(Boolean.TRUE, neqResult.get(0));
        assertEquals(Boolean.TRUE, neqResult.get(1));
    }

    @Test
    public void queryAndShapeBuiltinsStillWorkAlongsideNativeSql() {
        Object out = ZLang.create().eval(SALES
                + "native = SELECT SUM(amount) AS total FROM sales\n"
                + "viaQuery = query(\"SELECT SUM(amount) AS total FROM sales\", {sales: sales})\n"
                + "shaped = select(sales, {city: \"city\", doubled: r -> r.amount * 2})\n"
                + "[native[0].total, viaQuery[0].total, len(shaped), shaped[0].doubled]");
        List<?> result = (List<?>) out;
        assertEquals(550, num(result.get(0)));
        assertEquals(550, num(result.get(1)));
        assertEquals(4, num(result.get(2)));
        assertEquals(240, num(result.get(3)));
    }

    @Test
    public void sqlStatementCompilesWithoutNewOpcodesAndRetainsSourceOrder() {
        // 编译产物仍走既有 CALL_NAMED 内置，表变量按出现顺序收集并去重
        ZLang lang = ZLang.create().compile(SALES + USERS
                + "SELECT u.name FROM users u JOIN sales s ON u.id = s.id WHERE s.amount > 0");
        assertInstanceOf(List.class, lang.run());
        assertTrue(lang.chunk().constants.contains(
                "SELECT u . name FROM users u JOIN sales s ON u . id = s . id WHERE s . amount > 0"));
        assertTrue(lang.chunk().constants.stream().anyMatch(c ->
                c instanceof List && ((List<?>) c).equals(List.of("users", "sales"))));
    }
    @Test
    public void sqlInLambdaReturnArgumentAndListLiteralContexts() {
        Object out = ZLang.create().eval(SALES
                + "fn countAll(tbl) { return SELECT COUNT(*) AS c FROM tbl }\n"
                + "fn pickSql(tbl) {\n"
                + "  return SELECT city FROM tbl ORDER BY amount DESC LIMIT 1\n"
                + "}\n"
                + "mk = tbl -> SELECT SUM(amount) AS total FROM tbl\n"
                + "fromArg = countAll(SELECT * FROM sales)\n"
                + "inList = [SELECT city FROM sales WHERE id = 1, SELECT city FROM sales WHERE id = 3]\n"
                + "last = len(SELECT id FROM sales)\n"
                + "oneLine = SELECT id FROM sales WHERE id = 2; twoLine = SELECT id FROM sales WHERE id = 4\n"
                + "[fromArg, pickSql(sales), mk(sales), inList, last, oneLine[0].id, twoLine[0].id]");
        List<?> result = (List<?>) out;
        assertEquals(4, num(rows(result.get(0)).get(0).get("c")));
        assertEquals("深圳", rows(result.get(1)).get(0).get("city"));
        assertEquals(550, num(rows(result.get(2)).get(0).get("total")));
        List<?> inList = (List<?>) result.get(3);
        assertEquals("杭州", rows(inList.get(0)).get(0).get("city"));
        assertEquals("深圳", rows(inList.get(1)).get(0).get("city"));
        assertEquals(4, num(result.get(4)));
        assertEquals(2, num(result.get(5)));
        assertEquals(4, num(result.get(6)));
    }

    @Test
    public void emptyResultMixedCaseKeywordsCommentsAndImplicitAliases() {
        Object out = ZLang.create().eval("sales = [\n"
                + "  {id: 1, city: \"杭州\", amount: 120},\n"
                + "  {id: 2, city: \"上海\", amount: 80}\n"
                + "]\n"
                + "empty = SELECT id FROM sales WHERE id = 999\n"
                + "mixed = SeLeCt city cityName, amount amt FrOm sales WhErE amount >= 80 OrDeR bY amount DeSc\n"
                + "withComment = SELECT /* inline */ id FROM sales // trailing\n"
                + "nulls = SELECT COALESCE(null, 'fallback') AS v1, COALESCE(NULL, 'upper') AS v2, true AS t, TRUE AS t2 FROM sales WHERE id = 1\n"
                + "emptyLen = len(empty)\n"
                + "[emptyLen, mixed, withComment, nulls]");
        List<?> result = (List<?>) out;
        assertEquals(0, num(result.get(0)));
        List<Map<String, Object>> mixed = rows(result.get(1));
        assertEquals(2, mixed.size());
        assertEquals("杭州", mixed.get(0).get("cityName"));
        assertEquals(120, num(mixed.get(0).get("amt")));
        assertEquals("上海", mixed.get(1).get("cityName"));
        assertEquals(2, rows(result.get(2)).size());
        Map<String, Object> n = rows(result.get(3)).get(0);
        assertEquals("fallback", n.get("v1"));
        assertEquals("upper", n.get("v2"));
        assertEquals(Boolean.TRUE, n.get("t"));
        assertEquals(Boolean.TRUE, n.get("t2"));
    }

    @Test
    public void insertExpressionValuesUpdateEqualityAndCaseInsensitiveTable() {
        Object out = ZLang.create().eval("sales = [\n"
                + "  {id: 1, name: \"a\", qty: 2, amount: 10}\n"
                + "]\n"
                + "n1 = INSERT INTO sales (id, name, qty, amount) VALUES (2, UPPER('b'), 1 + 2, -5 + 15)\n"
                + "n2 = UPDATE sales SET qty = qty + 3, amount = amount * 2 WHERE id == 1\n"
                + "r = SELECT name, qty, amount FROM Sales ORDER BY id\n"
                + "[n1, n2, r, sales[0].qty, sales.size()]");
        List<?> result = (List<?>) out;
        assertEquals(1, num(result.get(0)));
        assertEquals(1, num(result.get(1)));
        List<Map<String, Object>> r = rows(result.get(2));
        assertEquals(2, r.size());
        assertEquals("a", r.get(0).get("name"));
        assertEquals(5, num(r.get(0).get("qty")));
        assertEquals(20, num(r.get(0).get("amount")));
        assertEquals("B", r.get(1).get("name"));
        assertEquals(3, num(r.get(1).get("qty")));
        assertEquals(10, num(r.get(1).get("amount")));
        assertEquals(5, num(result.get(3)));
        assertEquals(2, num(result.get(4)));
    }

}
