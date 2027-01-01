package com.zifang.util.devops.git.operations.jgit;

import com.zifang.util.devops.git.operations.GitClient;
import com.zifang.util.devops.git.operations.GitResult;
import com.zifang.util.devops.git.operations.core.GitBranch;
import com.zifang.util.devops.git.operations.core.GitRepository;
import com.zifang.util.devops.git.operations.core.GitStatus;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.transport.PushResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JGitExecutor 本地/远端分支、detached 状态与 push 拒绝检测测试（纯本地临时仓库，不出网）。
 */
public class JGitExecutorBehaviorTest {

    private final List<File> tempDirs = new ArrayList<>();
    private final JGitExecutor executor = new JGitExecutor();

    private File newTempDir(String prefix) throws Exception {
        File dir = Files.createTempDirectory(prefix).toFile();
        tempDirs.add(dir);
        return dir;
    }

    @AfterEach
    public void cleanup() {
        for (File dir : tempDirs) {
            deleteRecursive(dir);
        }
        tempDirs.clear();
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursive(c);
                }
            }
        }
        f.delete();
    }

    private static void write(File dir, String name, String content) throws Exception {
        try (FileWriter w = new FileWriter(new File(dir, name))) {
            w.write(content);
        }
    }

    private static RevCommit commitAll(File dir, String message) throws Exception {
        try (Git git = Git.open(dir)) {
            git.add().addFilepattern(".").call();
            PersonIdent ident = new PersonIdent("tester", "tester@example.com");
            RevCommit commit = git.commit().setMessage(message).setAuthor(ident).setCommitter(ident).call();
            return commit;
        }
    }

    private static Repository openRepository(File dir) throws Exception {
        return Git.open(dir).getRepository();
    }

    @Test
    public void statusDetectsDetachedHead() throws Exception {
        File dir = newTempDir("jgit-detached-");
        assertTrue(executor.init(dir).isSuccess());
        write(dir, "a.txt", "1");
        RevCommit commit = commitAll(dir, "first");
        GitRepository repo = GitClient.open(dir).getData();

        GitResult<GitStatus> before = executor.status(repo);
        assertTrue(before.isSuccess(), before.getMessage());
        assertFalse(before.getData().isDetached(), "正常分支不应判 detached");

        try (Git git = Git.open(dir)) {
            git.checkout().setName(commit.getName()).call();
        }
        GitResult<GitStatus> after = executor.status(repo);
        assertTrue(after.isSuccess(), after.getMessage());
        assertTrue(after.getData().isDetached(), "checkout SHA 后应判 detached");
    }

    @Test
    public void branchListLocalExcludesRemoteRefs() throws Exception {
        File dir = newTempDir("jgit-branch-");
        assertTrue(executor.init(dir).isSuccess());
        write(dir, "a.txt", "1");
        RevCommit commit = commitAll(dir, "first");
        GitRepository repo = GitClient.open(dir).getData();

        // 手工造一个远端跟踪引用 refs/remotes/origin/main
        try (Git git = Git.open(dir)) {
            RefUpdate update = git.getRepository().updateRef("refs/remotes/origin/main");
            update.setNewObjectId(commit.getId());
            update.setForceUpdate(true);
            assertEquals(RefUpdate.Result.NEW, update.update());
        }

        GitResult<List<GitBranch>> local = executor.branchList(repo, GitBranch.Type.LOCAL);
        assertTrue(local.isSuccess(), local.getMessage());
        assertFalse(local.getData().isEmpty());
        for (GitBranch b : local.getData()) {
            assertFalse(b.isRemote(), "LOCAL 列表不应含远端分支: " + b.getFullName());
            assertTrue(b.getFullName().startsWith("refs/heads/"), b.getFullName());
        }

        GitResult<List<GitBranch>> remote = executor.branchList(repo, GitBranch.Type.REMOTE);
        assertTrue(remote.isSuccess(), remote.getMessage());
        assertTrue(remote.getData().stream().anyMatch(b -> b.getFullName().equals("refs/remotes/origin/main")),
                remote.getData().toString());
    }

    @Test
    public void pushDetectsNonFastForwardRejection() throws Exception {
        File bare = newTempDir("jgit-bare-");
        try (Git ignored = Git.init().setBare(true).setDirectory(bare).call()) {
            // 初始化空 bare 仓库
        }
        File dirA = newTempDir("jgit-a-");
        assertTrue(executor.init(dirA).isSuccess());
        write(dirA, "a.txt", "base");
        commitAll(dirA, "base");
        GitRepository repoA = GitClient.open(dirA).getData();

        String branch;
        try (Git git = Git.open(dirA)) {
            branch = git.getRepository().getBranch();
        }
        String refspec = "refs/heads/" + branch + ":refs/heads/" + branch;
        String remoteUrl = bare.getAbsolutePath();

        GitResult<Iterable<PushResult>> first = executor.push(repoA, remoteUrl, refspec, null, null);
        assertTrue(first.isSuccess(), "首次推送应成功: " + first.getMessage());

        // 克隆到 B，提交并推送，使远端前进
        File dirB = newTempDir("jgit-b-");
        GitResult<GitRepository> cloned = executor.clone(remoteUrl, dirB, null, null);
        assertTrue(cloned.isSuccess(), "本地克隆失败: " + cloned.getMessage());
        write(dirB, "b.txt", "from-b");
        commitAll(dirB, "b commit");
        GitResult<Iterable<PushResult>> bPush = executor.push(cloned.getData(), remoteUrl, refspec, null, null);
        assertTrue(bPush.isSuccess(), "B 推送应成功: " + bPush.getMessage());

        // A 基于旧 base 做分叉提交后推送 → 非快进拒绝
        write(dirA, "a2.txt", "from-a");
        commitAll(dirA, "a divergent commit");
        GitResult<Iterable<PushResult>> rejected = executor.push(repoA, remoteUrl, refspec, null, null);
        assertFalse(rejected.isSuccess(), "非快进 push 不应返回成功");
        assertTrue(rejected.getMessage().contains("push 被拒绝"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("REJECTED_NONFASTFORWARD"), rejected.getMessage());
    }
}
