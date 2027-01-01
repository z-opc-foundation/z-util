package testclass;

import java.util.List;

/**
 * 反编译 P1 缺陷回归夹具：转义字符串、泛型方法基本类型参数、invokeinterface 调用。
 */
public class AuditDecompileFixture {

    public String escaped() {
        return "a\nb\"c\\d\t";
    }

    public <T> T passthrough(int index, T value) {
        return value;
    }

    public <T> T firstOf(int index, List<T> values, T fallback) {
        return values.isEmpty() ? fallback : values.get(index);
    }

    public void callSize(List<String> xs) {
        xs.size();
    }
}
