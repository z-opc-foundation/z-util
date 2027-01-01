package com.zifang.util.zlang.shape;

/**
 * 对象语言槽位里的函数值：表达式槽位除表达式字符串外，还可直接放一个可调用对象。
 * <p>
 * {@link ZShapeEngine} 各算子遇到槽位值是 {@code ShapeFunction}（或经
 * {@link Resolver} 解析出的函数）时按槽位语义求值：
 * 行级槽位（select / where / order / keyBy / tree / pivot.on / group.by / set.expr）
 * 传当前行对象；聚合槽位（group.agg / fold.agg）传组内行数组 {@code List<Map>}；
 * 模板槽位（into / set.value / 嵌套模板字段）传当前上下文对象。
 * <p>
 * 这是一个独立于具体脚本引擎的桥接接口：z-util-expr-zlang 侧的 ZScript 闭包经
 * 桥接类包装成本接口实现，因此 obj 模块不反向依赖 zlang。
 */
@FunctionalInterface
public interface ShapeFunction {

    /**
     * 在给定上下文上求值。
     *
     * @param input 行对象 / 行数组 / 模板上下文，由所在槽位的语义决定
     * @return 求值结果
     */
    Object apply(Object input);

    /** 把宿主语言的可调用值解析成 {@link ShapeFunction}；解析不了返回 null（按普通值处理）。 */
    @FunctionalInterface
    interface Resolver {
        ShapeFunction resolve(Object value);
    }
}
