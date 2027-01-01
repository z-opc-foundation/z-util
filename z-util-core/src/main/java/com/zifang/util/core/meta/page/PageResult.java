package com.zifang.util.core.meta.page;

import java.io.Serializable;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 分页结果封装。
 * <p>
 * 用于 API 分页数据的统一响应封装，与 z-meta-common 原有 PageResult 字段一致，
 * 迁移后统一由 z-util-core 提供，z-meta-common 的 PageResult 可删除。
 *
 * @param <T> 数据类型
 */
public class PageResult<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    private List<T> records;
    private long total;
    private long pageNum;
    private long pageSize;

    public PageResult() {
    }

    public PageResult(List<T> records, long total, long pageNum, long pageSize) {
        this.records = records;
        this.total = total;
        this.pageNum = pageNum;
        this.pageSize = pageSize;
    }

    public static <T> PageResult<T> empty(long pageNum, long pageSize) {
        return new PageResult<>(null, 0L, pageNum, pageSize);
    }

    /**
     * 按分页请求的页码/页大小构造结果。
     */
    public static <T> PageResult<T> of(List<T> records, long total, PageRequest request) {
        long pageNum = request == null || request.getCurrent() == null ? 1L : request.getCurrent();
        long pageSize = request == null || request.getSize() == null ? 10L : request.getSize();
        return new PageResult<>(records, total, pageNum, pageSize);
    }

    /**
     * 逐元素转换记录类型，保留总数与分页参数。
     */
    public <R> PageResult<R> map(Function<? super T, ? extends R> mapper) {
        List<R> mapped = records == null ? null
                : records.stream().map(mapper).collect(Collectors.toList());
        return new PageResult<>(mapped, total, pageNum, pageSize);
    }

    /**
     * 总页数；pageSize 非正时返回 0。
     */
    public long totalPages() {
        if (pageSize <= 0) {
            return 0L;
        }
        return (total + pageSize - 1) / pageSize;
    }

    /**
     * 是否还有下一页（受 pageSize 归一约束；pageSize 非正视为没有）。
     */
    public boolean hasNext() {
        return pageSize > 0 && pageNum * pageSize < total;
    }

    public List<T> getRecords() {
        return records;
    }

    public void setRecords(List<T> records) {
        this.records = records;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public long getPageNum() {
        return pageNum;
    }

    public void setPageNum(long pageNum) {
        this.pageNum = pageNum;
    }

    public long getPageSize() {
        return pageSize;
    }

    public void setPageSize(long pageSize) {
        this.pageSize = pageSize;
    }
}
