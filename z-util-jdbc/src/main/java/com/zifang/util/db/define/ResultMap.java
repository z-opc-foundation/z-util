package com.zifang.util.db.define;

import java.lang.annotation.*;

/**
 * 引用 XML 中定义的 {@code <resultMap>} 作为结果映射。
 * <p>
 * 标注在 Mapper 方法上，值为 XML 里 {@code resultMap} 的 id；支持先注册 Mapper
 * 再解析 XML 的延迟匹配（XML 解析完成后回填定位）。
 *
 * @see Select
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@Documented
public @interface ResultMap {
    /**
     * XML 中 {@code <resultMap id="...">} 的 id。
     */
    String value();
}
