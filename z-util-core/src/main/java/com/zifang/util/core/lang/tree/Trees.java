package com.zifang.util.core.lang.tree;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 树容器操作（补齐 {@link com.zifang.util.core.lang.TreeUtil} 只有「扁平 → 树」的缺口）。
 * <p>
 * 收编背景：z-lc 有完整的树容器（构建 / 铺平 / 挑子树 / 裁剪深度），
 * 而 z-ctc、z-team 干脆各自手写 {@code buildTree} —— 收口后这些都走这里。
 * <p>
 * 环防护：构建与遍历都做了环检测，脏数据（父子互指、自环）不会死循环，
 * 成环的节点按根节点处理。
 * <p>
 * 线程安全：无状态，线程安全（入参结构由调用方负责同步）。
 */
public final class Trees {

    private Trees() {
    }

    /**
     * 由扁平集合构建树，返回根节点列表（保持入参顺序）。
     * <p>
     * 会先清空每个节点已有的 children，避免重复挂载；
     * {@code parentId} 为 null / 找不到父节点 / 成环的节点都当作根。
     */
    public static <T> List<TreeNode<T>> build(Collection<TreeNode<T>> flat) {
        List<TreeNode<T>> roots = new ArrayList<>();
        if (flat == null || flat.isEmpty()) {
            return roots;
        }
        Map<String, TreeNode<T>> byId = new LinkedHashMap<>();
        for (TreeNode<T> node : flat) {
            if (node != null && node.getId() != null) {
                byId.putIfAbsent(node.getId(), node);
            }
        }
        for (TreeNode<T> node : flat) {
            if (node == null) {
                continue;
            }
            node.getChildren().clear();
            TreeNode<T> parent = node.getParentId() == null ? null : byId.get(node.getParentId());
            if (parent == null || parent == node || createsCycle(node, parent, byId)) {
                roots.add(node);
            } else {
                parent.addChild(node);
            }
        }
        return roots;
    }

    /**
     * 先序铺平（根在前，子节点紧随其后）。
     */
    public static <T> List<TreeNode<T>> flatten(Collection<TreeNode<T>> roots) {
        List<TreeNode<T>> out = new ArrayList<>();
        if (roots == null || roots.isEmpty()) {
            return out;
        }
        Set<TreeNode<T>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<TreeNode<T>> stack = new ArrayDeque<>();
        List<TreeNode<T>> reversed = new ArrayList<>(roots);
        Collections.reverse(reversed);
        for (TreeNode<T> root : reversed) {
            if (root != null) {
                stack.push(root);
            }
        }
        while (!stack.isEmpty()) {
            TreeNode<T> node = stack.pop();
            if (!visited.add(node)) {
                continue;
            }
            out.add(node);
            List<TreeNode<T>> children = node.getChildren();
            for (int i = children.size() - 1; i >= 0; i--) {
                TreeNode<T> child = children.get(i);
                if (child != null) {
                    stack.push(child);
                }
            }
        }
        return out;
    }

    /**
     * 按 id 找节点（先序），找不到返回 null。
     */
    public static <T> TreeNode<T> find(Collection<TreeNode<T>> roots, String id) {
        if (roots == null || id == null) {
            return null;
        }
        for (TreeNode<T> node : flatten(roots)) {
            if (id.equals(node.getId())) {
                return node;
            }
        }
        return null;
    }

    /**
     * 就地裁剪深度：{@code maxDepth = 0} 只留根一层，{@code 1} 留两层，以此类推。
     */
    public static <T> void limitDepth(Collection<TreeNode<T>> roots, int maxDepth) {
        if (roots == null) {
            return;
        }
        for (TreeNode<T> root : roots) {
            if (root != null) {
                limitDepth(root, maxDepth, new HashSet<>());
            }
        }
    }

    private static <T> void limitDepth(TreeNode<T> node, int remaining, Set<TreeNode<T>> visited) {
        if (!visited.add(node)) {
            return;
        }
        if (remaining <= 0) {
            node.getChildren().clear();
            return;
        }
        for (TreeNode<T> child : new ArrayList<>(node.getChildren())) {
            if (child != null) {
                limitDepth(child, remaining - 1, visited);
            }
        }
    }

    /**
     * 从根到指定 id 的 id 路径（含两端）；找不到返回空列表。
     */
    public static <T> List<String> pathOf(Collection<TreeNode<T>> roots, String id) {
        List<String> path = new ArrayList<>();
        if (roots == null || id == null) {
            return path;
        }
        for (TreeNode<T> root : roots) {
            if (root != null && collectPath(root, id, path, new HashSet<>())) {
                return path;
            }
        }
        return new ArrayList<>();
    }

    private static <T> boolean collectPath(TreeNode<T> node, String id, List<String> path, Set<TreeNode<T>> visited) {
        if (!visited.add(node)) {
            return false;
        }
        path.add(node.getId());
        if (id.equals(node.getId())) {
            return true;
        }
        for (TreeNode<T> child : node.getChildren()) {
            if (child != null && collectPath(child, id, path, visited)) {
                return true;
            }
        }
        path.remove(path.size() - 1);
        return false;
    }

    private static <T> boolean createsCycle(TreeNode<T> node, TreeNode<T> parent, Map<String, TreeNode<T>> byId) {
        Set<String> seen = new HashSet<>();
        TreeNode<T> current = parent;
        while (current != null) {
            if (current == node) {
                return true;
            }
            if (current.getId() == null || !seen.add(current.getId())) {
                return true;
            }
            current = current.getParentId() == null ? null : byId.get(current.getParentId());
        }
        return false;
    }
}
