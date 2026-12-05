package com.zifang.util.core.lang.tree;

import java.util.ArrayList;
import java.util.List;

/**
 * 通用树节点（收编 z-lc {@code TreeNode}，去掉领域字段与 lombok）。
 * <p>
 * 与 z-lc 版的差异：那里有「业务 id / 树节点 id」双 id 设计，这里只保留
 * {@link #getId()}/{@link #getParentId()} 一套，附带信息统一放 {@link #getPayload()} ——
 * 需要双 id 的调用方把另一套塞进 payload 即可，不必让工具类替它做决定。
 * <p>
 * 线程安全：非线程安全（可变结构），跨线程共享需调用方自行同步。
 *
 * @param <T> 节点附带信息类型
 */
public class TreeNode<T> {

    private String id;
    private String parentId;
    private String name;
    private T payload;
    private final List<TreeNode<T>> children = new ArrayList<>();

    public TreeNode() {
    }

    public TreeNode(String id, String parentId, String name) {
        this.id = id;
        this.parentId = parentId;
        this.name = name;
    }

    public static <T> TreeNode<T> of(String id, String parentId, String name, T payload) {
        TreeNode<T> node = new TreeNode<>(id, parentId, name);
        node.setPayload(payload);
        return node;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getParentId() {
        return parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public T getPayload() {
        return payload;
    }

    public void setPayload(T payload) {
        this.payload = payload;
    }

    /** 子节点列表（活列表，可直接增删）。 */
    public List<TreeNode<T>> getChildren() {
        return children;
    }

    public TreeNode<T> addChild(TreeNode<T> child) {
        if (child != null) {
            children.add(child);
        }
        return this;
    }

    public boolean isLeaf() {
        return children.isEmpty();
    }

    @Override
    public String toString() {
        return "TreeNode{id=" + id + ", parentId=" + parentId + ", name=" + name
                + ", children=" + children.size() + "}";
    }
}
