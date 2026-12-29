package com.zifang.util.core.lang.tree;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 树容器的正反两侧：正常结构挂对、脏数据（自环 / 互指 / 父不存在）不成环不死循环。
 */
public class TreesTest {

    private static List<TreeNode<String>> flat() {
        return new ArrayList<>(Arrays.asList(
                TreeNode.of("1", null, "根", "p1"),
                TreeNode.of("2", "1", "子A", "p2"),
                TreeNode.of("3", "1", "子B", "p3"),
                TreeNode.of("4", "2", "孙", "p4")));
    }

    @Test
    public void buildAttachesChildrenToParents() {
        List<TreeNode<String>> roots = Trees.build(flat());
        assertEquals(1, roots.size());
        TreeNode<String> root = roots.get(0);
        assertEquals("1", root.getId());
        assertEquals(2, root.getChildren().size());
        assertEquals("4", root.getChildren().get(0).getChildren().get(0).getId());
    }

    @Test
    public void unknownParentBecomesRoot() {
        List<TreeNode<String>> nodes = new ArrayList<>(Arrays.asList(
                TreeNode.of("1", null, "根", null),
                TreeNode.of("2", "不存在", "孤儿", null)));
        List<TreeNode<String>> roots = Trees.build(nodes);
        assertEquals(2, roots.size());
    }

    @Test
    public void selfParentBecomesRoot() {
        List<TreeNode<String>> nodes = new ArrayList<>(Arrays.asList(TreeNode.of("1", "1", "自环", null)));
        List<TreeNode<String>> roots = Trees.build(nodes);
        assertEquals(1, roots.size());
        assertTrue(roots.get(0).isLeaf());
    }

    @Test
    public void mutualCycleDoesNotHangAndBecomesRoots() {
        List<TreeNode<String>> nodes = new ArrayList<>(Arrays.asList(
                TreeNode.of("1", "2", "A", null),
                TreeNode.of("2", "1", "B", null)));
        List<TreeNode<String>> roots = Trees.build(nodes);
        assertEquals(2, roots.size());
    }

    @Test
    public void rebuildClearsPreviousChildren() {
        List<TreeNode<String>> nodes = flat();
        Trees.build(nodes);
        List<TreeNode<String>> rootsAgain = Trees.build(nodes);
        assertEquals(1, rootsAgain.size());
        assertEquals( 2,  rootsAgain.get(0).getChildren().size(), "重复构建不得把子节点挂两遍");
    }

    @Test
    public void flattenIsPreOrder() {
        List<TreeNode<String>> roots = Trees.build(flat());
        List<String> ids = new ArrayList<>();
        for (TreeNode<String> n : Trees.flatten(roots)) {
            ids.add(n.getId());
        }
        assertEquals(Arrays.asList("1", "2", "4", "3"), ids);
    }

    @Test
    public void findById() {
        List<TreeNode<String>> roots = Trees.build(flat());
        assertNotNull(Trees.find(roots, "4"));
        assertEquals("孙", Trees.find(roots, "4").getName());
        assertNull(Trees.find(roots, "不存在"));
        assertNull(Trees.find(roots, null));
        assertNull(Trees.find(null, "1"));
    }

    @Test
    public void limitDepthKeepsRequestedLevels() {
        List<TreeNode<String>> roots = Trees.build(flat());
        Trees.limitDepth(roots, 1);
        TreeNode<String> root = roots.get(0);
        assertEquals(2, root.getChildren().size());
        assertTrue( root.getChildren().get(0).isLeaf(), "第二层以下被裁掉");

        List<TreeNode<String>> roots0 = Trees.build(flat());
        Trees.limitDepth(roots0, 0);
        assertTrue(roots0.get(0).isLeaf());
    }

    @Test
    public void pathOfReturnsBreadcrumb() {
        List<TreeNode<String>> roots = Trees.build(flat());
        assertEquals(Arrays.asList("1", "2", "4"), Trees.pathOf(roots, "4"));
        assertTrue(Trees.pathOf(roots, "不存在").isEmpty());
        assertTrue(Trees.pathOf(null, "1").isEmpty());
    }

    @Test
    public void emptyAndNullInputsAreSafe() {
        assertTrue(Trees.build(null).isEmpty());
        assertTrue(Trees.build(new ArrayList<>()).isEmpty());
        assertTrue(Trees.flatten(null).isEmpty());
        Trees.limitDepth(null, 1);
    }
}
