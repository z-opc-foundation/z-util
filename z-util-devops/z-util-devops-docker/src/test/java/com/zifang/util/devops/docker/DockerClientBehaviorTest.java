package com.zifang.util.devops.docker;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DockerClient 命令构造、超时与 stdin 行为测试（不依赖真实 Docker）。
 */
public class DockerClientBehaviorTest {

    @Test
    public void dockerCmdInjectsHostForTcpAndUnix() {
        String[] tcp = new DockerClient("tcp://localhost:2375").dockerCmd("ps");
        assertEquals(Arrays.asList("docker", "-H", "tcp://localhost:2375", "ps"), Arrays.asList(tcp));

        String[] unix = new DockerClient().dockerCmd("ps");
        assertEquals(Arrays.asList("docker", "-H", "unix:///var/run/docker.sock", "ps"), Arrays.asList(unix));
    }

    @Test
    public void dockerCmdOmitsHostWhenNullOrBlank() {
        String[] nullHost = new DockerClient(null).dockerCmd("ps");
        assertEquals(Arrays.asList("docker", "ps"), Arrays.asList(nullHost));
        assertFalse(Arrays.asList(nullHost).contains("null"));
        assertEquals(Arrays.asList("docker", "ps"), Arrays.asList(new DockerClient("  ").dockerCmd("ps")));
    }

    @Test
    public void createContainerCmdPlacesImageBeforeContainerCommand() {
        String[] cmd = new DockerClient(null).createContainerCmd("nginx:latest", "web", "sh", "-c", "echo hi");
        assertEquals("run", cmd[1]);
        assertEquals("-d", cmd[2]);
        assertEquals("--name", cmd[3]);
        assertEquals("web", cmd[4]);
        assertEquals("nginx:latest", cmd[5]);
        assertEquals(Arrays.asList("sh", "-c", "echo hi"), Arrays.asList(cmd[6], cmd[7], cmd[8]));
    }

    @Test
    public void buildImageCmdUsesDockerfileParentAsContext() {
        String[] cmd = new DockerClient(null).buildImageCmd("/tmp/proj/docker/Dockerfile", "app", "1.0");
        assertEquals("build", cmd[1]);
        assertEquals("/tmp/proj/docker", cmd[cmd.length - 1]);
        assertEquals("/tmp/proj/docker/Dockerfile", cmd[cmd.length - 2]);
        assertEquals("-f", cmd[cmd.length - 3]);
        assertEquals("app:1.0", cmd[cmd.length - 4]);
        assertEquals("-t", cmd[cmd.length - 5]);

        String[] relative = new DockerClient(null).buildImageCmd("Dockerfile", "app", "1.0");
        assertEquals(".", relative[relative.length - 1]);
    }

    @Test
    public void loginCmdUsesPasswordStdinNotPasswordArg() {
        String[] cmd = new DockerClient(null).loginCmd("registry.example.com", "user");
        assertTrue(Arrays.asList(cmd).contains("--password-stdin"));
        assertFalse(Arrays.asList(cmd).contains("-p"));
        assertFalse(Arrays.asList(cmd).contains("--password"));
        assertEquals("registry.example.com", cmd[2]);
        assertEquals("-u", cmd[3]);
        assertEquals("user", cmd[4]);
    }

    private static Object invokeRunCapturing(DockerClient client, long timeout, boolean throwOnFailure,
                                             String stdin, String... command) throws Exception {
        Method m = DockerClient.class.getDeclaredMethod("runCapturing",
                long.class, boolean.class, String.class, String[].class);
        m.setAccessible(true);
        try {
            return m.invoke(client, timeout, throwOnFailure, stdin, command);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw (Exception) e.getCause();
        }
    }

    @Test
    public void runCapturingReadsMergedOutputAndClosesStdin() throws Exception {
        // cat 读到 EOF 才退出：runCapturing 必须关闭 stdin 才能正常返回
        Object result = invokeRunCapturing(new DockerClient(null), 5, true, null,
                "sh", "-c", "cat; echo err >&2; echo done");
        String out = String.valueOf(result);
        assertTrue(out.contains("done"), out);
        assertTrue(out.contains("err"), out);
    }

    @Test
    public void runCapturingTimesOut() throws Exception {
        long start = System.currentTimeMillis();
        RuntimeException ex = assertThrows(RuntimeException.class, () -> invokeRunCapturing(
                new DockerClient(null), 1, true, null, "sh", "-c", "sleep 10"));
        assertTrue(ex.getMessage().contains("超时"), ex.getMessage());
        assertTrue(System.currentTimeMillis() - start < 5000);
    }

    @Test
    public void runCapturingSilentFailureReturnsOutputAndThrowsWhenRequested() throws Exception {
        Object silent = invokeRunCapturing(new DockerClient(null), 5, false, null,
                "sh", "-c", "echo boom; exit 3");
        assertEquals("boom", String.valueOf(silent));
        RuntimeException ex = assertThrows(RuntimeException.class, () -> invokeRunCapturing(
                new DockerClient(null), 5, true, null, "sh", "-c", "echo boom; exit 3"));
        assertTrue(ex.getMessage().contains("非零退出码 3"), ex.getMessage());
    }

    @Test
    public void runCapturingFeedsStdin() throws Exception {
        Object result = invokeRunCapturing(new DockerClient(null), 5, true, "secret-pass",
                "sh", "-c", "read line; echo got:$line");
        assertEquals("got:secret-pass", String.valueOf(result));
    }
}
