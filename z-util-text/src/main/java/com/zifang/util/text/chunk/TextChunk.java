package com.zifang.util.text.chunk;

/**
 * 一个文本块。
 * <p>
 * 收编时把 z-kb 的 {@code Chunk} 领域模型剥成这个不可变记录：领域字段（docId、向量、模型标识）
 * 留在调用方，这里只保留「切分本身」的产物。
 *
 * @param headingPath 标题路径（如 {@code "指南 > 安装 > 依赖"}），无标题时为空串
 * @param text        块正文
 * @param ordinal     在整篇文档里的序号（从 0 起）
 */
public record TextChunk(String headingPath, String text, int ordinal) {
}
