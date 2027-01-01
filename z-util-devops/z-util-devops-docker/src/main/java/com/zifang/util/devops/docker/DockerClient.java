package com.zifang.util.devops.docker;

import com.zifang.util.core.lang.StringUtil;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;
import com.zifang.util.devops.docker.dto.ContainerDTO;
import com.zifang.util.devops.docker.dto.ImageDTO;
import com.zifang.util.devops.docker.dto.NetworkDTO;
import com.zifang.util.devops.docker.dto.VolumeDTO;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Docker 命令封装客户端
 * <p>
 * 通过 docker CLI 执行命令，解析 JSON 输出，
 * 提供容器、镜像、网络、卷等资源的完整管理操作。
 *
 * @author zifang
 * @version 1.0.0
 */
public class DockerClient {

    private static final Logger LOGGER = Logger.getLogger(DockerClient.class.getName());
    /** 常规 docker 命令超时（秒） */
    private static final long DEFAULT_TIMEOUT_SECONDS = 60L;
    /** 拉取/推送/构建等可能较慢的命令超时（秒） */
    private static final long LONG_TIMEOUT_SECONDS = 600L;
    private static final Pattern SIZE_PATTERN = Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)\\s*([A-Z]*)$");

    private final String dockerHost;

    /**
     * 使用默认 docker socket
     */
    public DockerClient() {
        this("unix:///var/run/docker.sock");
    }

    /**
     * 指定 docker host
     *
     * @param dockerHost unix:///var/run/docker.sock 或 tcp://host:2375
     */
    public DockerClient(String dockerHost) {
        this.dockerHost = dockerHost;
    }

    // ==================== 内部工具方法 ====================

    /**
     * 构造 docker 命令行：dockerHost 非空时统一注入 {@code -H <host>}，
     * 同时支持 unix:// 与 tcp://（以及 ssh://）等所有 docker context 形式。
     */
    String[] dockerCmd(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        if (dockerHost != null && !dockerHost.trim().isEmpty()) {
            cmd.add("-H");
            cmd.add(dockerHost.trim());
        }
        cmd.addAll(Arrays.asList(args));
        return cmd.toArray(new String[0]);
    }

    private String execToString(String... cmd) {
        return runCapturing(DEFAULT_TIMEOUT_SECONDS, true, null, cmd);
    }

    private String execToStringSilently(String... cmd) {
        return runCapturing(DEFAULT_TIMEOUT_SECONDS, false, null, cmd);
    }

    private String execToString(long timeoutSeconds, String... cmd) {
        return runCapturing(timeoutSeconds, true, null, cmd);
    }

    private String execToStringSilently(long timeoutSeconds, String... cmd) {
        return runCapturing(timeoutSeconds, false, null, cmd);
    }

    private int execExitCode(String... cmd) {
        return execExitCode(DEFAULT_TIMEOUT_SECONDS, null, cmd);
    }

    /**
     * 标准输入喂给子进程（用于 {@code docker login --password-stdin}，避免口令进 argv）。
     */
    private int execExitCodeWithStdin(String stdin, String... cmd) {
        return execExitCode(DEFAULT_TIMEOUT_SECONDS, stdin, cmd);
    }

    private int execExitCode(long timeoutSeconds, String stdin, String... cmd) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            process = pb.start();
            if (stdin != null) {
                try (OutputStream os = process.getOutputStream()) {
                    os.write(stdin.getBytes(StandardCharsets.UTF_8));
                    os.write('\n');
                }
            } else {
                process.getOutputStream().close();
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                LOGGER.warning("docker 命令执行超时（" + timeoutSeconds + "s）: " + String.join(" ", cmd));
                return -1;
            }
            return process.exitValue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return -1;
        } catch (Exception e) {
            if (process != null) {
                process.destroyForcibly();
            }
            LOGGER.log(Level.WARNING, "执行 docker 命令失败: " + String.join(" ", cmd), e);
            return -1;
        }
    }

    /**
     * 执行命令并捕获 stdout+stderr（并发读取，带超时；关闭子进程 stdin 防止 hang）。
     *
     * @param timeoutSeconds 超时秒数
     * @param throwOnFailure true 时异常/超时抛 RuntimeException；false 时记日志并返回空串
     * @param stdin          写入 stdin 的内容（可空）
     * @param cmd            完整命令行
     */
    private String runCapturing(long timeoutSeconds, boolean throwOnFailure, String stdin, String... cmd) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            process = pb.start();
            Process proc = process;
            if (stdin != null) {
                try (OutputStream os = proc.getOutputStream()) {
                    os.write(stdin.getBytes(StandardCharsets.UTF_8));
                    os.write('\n');
                }
            } else {
                proc.getOutputStream().close();
            }
            StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        synchronized (sb) {
                            sb.append(line).append('\n');
                        }
                    }
                } catch (IOException ignored) {
                    // 进程被销毁/流关闭
                }
            }, "docker-cli-reader");
            reader.setDaemon(true);
            reader.start();

            boolean finished;
            try {
                finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                proc.destroyForcibly();
                if (throwOnFailure) {
                    throw new RuntimeException("执行 docker 命令被中断: " + String.join(" ", cmd), e);
                }
                return "";
            }
            if (!finished) {
                proc.destroyForcibly();
                reader.join(1000);
                String msg = "执行 docker 命令超时（" + timeoutSeconds + "s）: " + String.join(" ", cmd);
                if (throwOnFailure) {
                    throw new RuntimeException(msg);
                }
                LOGGER.warning(msg);
                return "";
            }
            reader.join(2000);
            String output;
            synchronized (sb) {
                output = sb.toString().trim();
            }
            int exit = proc.exitValue();
            if (exit != 0) {
                String msg = "docker 命令返回非零退出码 " + exit + ": " + String.join(" ", cmd)
                        + (output.isEmpty() ? "" : " | " + output);
                LOGGER.log(Level.WARNING, msg);
                if (throwOnFailure) {
                    throw new RuntimeException(msg);
                }
            }
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            if (throwOnFailure) {
                throw new RuntimeException("执行 docker 命令失败: " + String.join(" ", cmd), e);
            }
            return "";
        } catch (IOException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            if (throwOnFailure) {
                throw new RuntimeException("执行 docker 命令失败: " + String.join(" ", cmd), e);
            }
            LOGGER.log(Level.WARNING, "执行 docker 命令失败: " + String.join(" ", cmd), e);
            return "";
        } catch (RuntimeException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            if (throwOnFailure) {
                throw e;
            }
            LOGGER.log(Level.WARNING, "执行 docker 命令失败: " + String.join(" ", cmd), e);
            return "";
        }
    }

    // ==================== 容器操作 ====================

    /**
     * 列出所有容器
     *
     * @param all true 包含已停止的容器
     */
    public List<ContainerDTO> listContainers(boolean all) {
        String[] cmd = dockerCmd("ps", "-a", "--format", "{{json .}}");
        String output = execToString(cmd);
        List<ContainerDTO> list = new ArrayList<>();
        if (StringUtil.isBlank(output)) {
            return list;
        }
        for (String line : output.split("\n")) {
            if (StringUtil.isBlank(line)) {
                continue;
            }
            ContainerDTO dto = JsonUtil.fromJson(line, ContainerDTO.class);
            list.add(dto);
        }
        if (!all) {
            list.removeIf(c -> !"running".equalsIgnoreCase(c.getState()));
        }
        return list;
    }

    /**
     * 列出所有容器（包括已停止）
     */
    public List<ContainerDTO> listAllContainers() {
        return listContainers(true);
    }

    /**
     * 列出运行中的容器
     */
    public List<ContainerDTO> listRunningContainers() {
        return listContainers(false);
    }

    /**
     * 创建并启动容器
     *
     * @param image 镜像
     * @param name  容器名
     * @param cmd   启动命令
     * @return 容器ID
     */
    public String createContainer(String image, String name, String... cmd) {
        return execToString(createContainerCmd(image, name, cmd)).trim();
    }

    /**
     * 构造 {@code docker run -d --name <name> [options...] <image> <container cmd...>}。
     * 顺序必须遵守 docker CLI 语法：镜像名之后的参数才是容器内命令。
     */
    String[] createContainerCmd(String image, String name, String... cmd) {
        List<String> args = new ArrayList<>();
        args.add("run");
        args.add("-d");
        args.add("--name");
        args.add(name);
        args.add(image);
        if (cmd != null) {
            for (String c : cmd) {
                args.add(c);
            }
        }
        return dockerCmd(args.toArray(new String[0]));
    }

    /**
     * 启动容器
     */
    public void startContainer(String containerIdOrName) {
        execToStringSilently(dockerCmd("start", containerIdOrName));
    }

    /**
     * 停止容器
     */
    public void stopContainer(String containerIdOrName) {
        execToStringSilently(dockerCmd("stop", containerIdOrName));
    }

    /**
     * 重启容器
     */
    public void restartContainer(String containerIdOrName) {
        execToStringSilently(dockerCmd("restart", containerIdOrName));
    }

    /**
     * 删除容器
     *
     * @param containerIdOrName 容器ID或名称
     * @param force             强制删除
     */
    public void removeContainer(String containerIdOrName, boolean force) {
        String[] cmd = force
                ? dockerCmd("rm", "-f", containerIdOrName)
                : dockerCmd("rm", containerIdOrName);
        execToStringSilently(cmd);
    }

    /**
     * 强制删除容器
     */
    public void forceRemoveContainer(String containerIdOrName) {
        removeContainer(containerIdOrName, true);
    }

    /**
     * 暂停容器
     */
    public void pauseContainer(String containerIdOrName) {
        execToStringSilently(dockerCmd("pause", containerIdOrName));
    }

    /**
     * 取消暂停
     */
    public void unpauseContainer(String containerIdOrName) {
        execToStringSilently(dockerCmd("unpause", containerIdOrName));
    }

    /**
     * 杀掉容器
     */
    public void killContainer(String containerIdOrName) {
        execToStringSilently(dockerCmd("kill", containerIdOrName));
    }

    /**
     * 重命名容器
     */
    public void renameContainer(String containerIdOrName, String newName) {
        execToStringSilently(dockerCmd("rename", containerIdOrName, newName));
    }

    /**
     * 获取容器详细信息
     */
    public ContainerDTO inspectContainer(String containerIdOrName) {
        String output = execToString(dockerCmd("inspect", containerIdOrName));
        if (StringUtil.isBlank(output)) {
            return null;
        }
        JsonArray array = JsonUtil.parseArray(output);
        if (array.size() == 0) {
            return null;
        }
        JsonObject obj = array.getJsonObject(0);
        ContainerDTO dto = new ContainerDTO();
        dto.setId(getJsonString(obj, "Id"));
        dto.setName(getJsonString(obj, "Name"));
        dto.setImage(getJsonString(obj, "Config", "Image"));
        JsonObject stateObj = obj.containsKey("State") ? obj.getJsonObject("State") : null;
        if (stateObj != null) {
            dto.setState(getJsonString(stateObj, "Status"));
            dto.setStatus(getJsonString(stateObj, "Status"));
        }
        JsonObject configObj = obj.containsKey("Config") ? obj.getJsonObject("Config") : null;
        if (configObj != null) {
            dto.setCommand(getJsonString(configObj, "Cmd"));
        }
        return dto;
    }

    /**
     * 获取容器日志
     *
     * @param containerIdOrName 容器ID或名称
     * @param tail              显示尾行数，null表示全部
     */
    public String getContainerLogs(String containerIdOrName, Integer tail) {
        String[] cmd;
        if (tail != null) {
            cmd = dockerCmd("logs", "--tail", String.valueOf(tail), containerIdOrName);
        } else {
            cmd = dockerCmd("logs", containerIdOrName);
        }
        return execToStringSilently(cmd);
    }

    /**
     * 获取容器日志（最后100行）
     */
    public String getContainerLogs(String containerIdOrName) {
        return getContainerLogs(containerIdOrName, 100);
    }

    /**
     * 容器内执行命令
     */
    public String execContainer(String containerIdOrName, String... command) {
        List<String> args = new ArrayList<>();
        args.add("exec");
        args.add(containerIdOrName);
        args.addAll(Arrays.asList(command));
        return execToString(dockerCmd(args.toArray(new String[0])));
    }

    /**
     * 在容器内交互式执行命令
     */
    public String execContainerInteractive(String containerIdOrName, String... command) {
        List<String> args = new ArrayList<>();
        args.add("exec");
        args.add("-i");
        args.add(containerIdOrName);
        args.addAll(Arrays.asList(command));
        // runCapturing 会立即关闭子进程 stdin：没有调用方输入通道时 exec -i 不再永久阻塞
        return execToString(dockerCmd(args.toArray(new String[0])));
    }

    /**
     * 提交容器为镜像
     */
    public String commitContainer(String containerIdOrName, String repository, String tag) {
        String[] cmd = dockerCmd("commit", containerIdOrName, repository + ":" + tag);
        return execToString(cmd);
    }

    /**
     * 容器文件变更
     */
    public List<String> containerDiff(String containerIdOrName) {
        String output = execToString(dockerCmd("diff", containerIdOrName));
        List<String> diffs = new ArrayList<>();
        for (String line : output.split("\n")) {
            if (StringUtil.isNotBlank(line)) {
                diffs.add(line);
            }
        }
        return diffs;
    }

    /**
     * 容器资源使用统计
     */
    public DockerClient.StatsDTO getContainerStats(String containerIdOrName) {
        StatsDTO stats = new StatsDTO();
        String output = execToString(dockerCmd("stats", "--no-stream", "--format", "{{json .}}", containerIdOrName));
        if (StringUtil.isBlank(output)) {
            return stats;
        }
        JsonObject obj = JsonUtil.parseObject(output);
        String cpuStr = getJsonString(obj, "CPUPerc");
        String memStr = getJsonString(obj, "MemPerc");
        String netStr = getJsonString(obj, "NetIO");
        String blockStr = getJsonString(obj, "BlockIO");

        if (cpuStr != null) {
            stats.setCpuPercent(parsePercent(cpuStr));
        }
        if (memStr != null) {
            stats.setMemoryPercent(parsePercent(memStr));
        }
        if (netStr != null) {
            String[] parts = netStr.split("/");
            if (parts.length == 2) {
                stats.setNetworkRx(parseSize(parts[0]));
                stats.setNetworkTx(parseSize(parts[1]));
            }
        }
        if (blockStr != null) {
            String[] parts = blockStr.split("/");
            if (parts.length == 2) {
                stats.setBlockRead(parseSize(parts[0]));
                stats.setBlockWrite(parseSize(parts[1]));
            }
        }
        return stats;
    }

    /**
     * 端口映射
     */
    public void portContainer(String containerIdOrName) {
        execToString(dockerCmd("port", containerIdOrName));
    }

    // ==================== 镜像操作 ====================

    /**
     * 列出所有镜像
     */
    public List<ImageDTO> listImages() {
        String output = execToString(dockerCmd("images", "--format", "{{json .}}"));
        List<ImageDTO> list = new ArrayList<>();
        if (StringUtil.isBlank(output)) {
            return list;
        }
        for (String line : output.split("\n")) {
            if (StringUtil.isBlank(line)) {
                continue;
            }
            ImageDTO dto = JsonUtil.fromJson(line, ImageDTO.class);
            list.add(dto);
        }
        return list;
    }

    /**
     * 拉取镜像
     */
    public void pullImage(String image, String tag) {
        execToStringSilently(LONG_TIMEOUT_SECONDS, dockerCmd("pull", image + ":" + tag));
    }

    /**
     * 推送镜像
     */
    public void pushImage(String image, String tag) {
        execToStringSilently(LONG_TIMEOUT_SECONDS, dockerCmd("push", image + ":" + tag));
    }

    /**
     * 删除镜像
     *
     * @param imageIdOrName 镜像ID或名称
     * @param force         强制删除
     */
    public void removeImage(String imageIdOrName, boolean force) {
        String[] cmd = force
                ? dockerCmd("rmi", "-f", imageIdOrName)
                : dockerCmd("rmi", imageIdOrName);
        execToStringSilently(cmd);
    }

    /**
     * 强制删除镜像
     */
    public void forceRemoveImage(String imageIdOrName) {
        removeImage(imageIdOrName, true);
    }

    /**
     * 标记镜像
     */
    public void tagImage(String imageIdOrName, String repository, String tag) {
        execToStringSilently(dockerCmd("tag", imageIdOrName, repository + ":" + tag));
    }

    /**
     * 获取镜像详细信息
     */
    public ImageDTO inspectImage(String imageIdOrName) {
        String output = execToString(dockerCmd("image", "inspect", imageIdOrName));
        if (StringUtil.isBlank(output)) {
            return null;
        }
        JsonArray array = JsonUtil.parseArray(output);
        if (array.size() == 0) {
            return null;
        }
        JsonObject obj = array.getJsonObject(0);
        ImageDTO dto = new ImageDTO();
        dto.setId(getJsonString(obj, "Id"));
        dto.setCreated(getJsonString(obj, "Created"));
        dto.setSize(getJsonString(obj, "Size"));
        if (obj.containsKey("RepoTags")) {
            JsonArray tags = obj.getJsonArray("RepoTags");
            List<String> repoTags = new ArrayList<>();
            for (Object e : tags) {
                repoTags.add(e == null ? null : String.valueOf(e));
            }
            dto.setRepoTags(repoTags);
        }
        return dto;
    }

    /**
     * 构建镜像
     *
     * @param dockerFilePath Dockerfile 路径
     * @param imageName      镜像名
     * @param tag            标签
     * @return 镜像ID
     */
    public String buildImage(String dockerFilePath, String imageName, String tag) {
        return execToString(LONG_TIMEOUT_SECONDS, buildImageCmd(dockerFilePath, imageName, tag));
    }

    /**
     * 构建上下文取 Dockerfile 所在目录，而不是固定 "."。
     */
    String[] buildImageCmd(String dockerFilePath, String imageName, String tag) {
        String context = ".";
        if (dockerFilePath != null) {
            java.io.File dockerFile = new java.io.File(dockerFilePath);
            java.io.File parent = dockerFile.getParentFile();
            context = parent == null ? "." : parent.getPath();
        }
        return dockerCmd("build", "-t", imageName + ":" + tag, "-f", dockerFilePath, context);
    }

    /**
     * 镜像历史
     */
    public String imageHistory(String imageIdOrName) {
        return execToString(dockerCmd("history", imageIdOrName));
    }

    /**
     * 登录镜像仓库
     */
    public int login(String registry, String username, String password) {
        // 口令走 stdin（--password-stdin），避免出现在 argv / ps 输出里
        return execExitCodeWithStdin(password == null ? "" : password,
                loginCmd(registry, username));
    }

    String[] loginCmd(String registry, String username) {
        return dockerCmd("login", registry, "-u", username, "--password-stdin");
    }

    /**
     * 登出镜像仓库
     */
    public int logout(String registry) {
        return execExitCode(dockerCmd("logout", registry));
    }

    /**
     * 清理悬空镜像
     */
    public void pruneImages() {
        execToStringSilently(dockerCmd("image", "prune", "-f"));
    }

    // ==================== 网络操作 ====================

    /**
     * 列出所有网络
     */
    public List<NetworkDTO> listNetworks() {
        String output = execToString(dockerCmd("network", "ls", "--format", "{{json .}}"));
        List<NetworkDTO> list = new ArrayList<>();
        if (StringUtil.isBlank(output)) {
            return list;
        }
        for (String line : output.split("\n")) {
            if (StringUtil.isBlank(line)) {
                continue;
            }
            JsonObject obj = JsonUtil.parseObject(line);
            NetworkDTO dto = new NetworkDTO();
            dto.setId(getJsonString(obj, "ID"));
            dto.setName(getJsonString(obj, "Name"));
            dto.setDriver(getJsonString(obj, "Driver"));
            dto.setScope(getJsonString(obj, "Scope"));
            list.add(dto);
        }
        return list;
    }

    /**
     * 创建网络
     *
     * @param name   网络名
     * @param driver 驱动（bridge/host/overlay）
     * @param subnet 子网
     */
    public String createNetwork(String name, String driver, String subnet) {
        List<String> args = new ArrayList<>(Arrays.asList("network", "create", "--driver", driver));
        if (StringUtil.isNotBlank(subnet)) {
            args.add("--subnet");
            args.add(subnet);
        }
        args.add(name);
        return execToString(dockerCmd(args.toArray(new String[0])));
    }

    /**
     * 创建 bridge 网络
     */
    public String createBridgeNetwork(String name) {
        return createNetwork(name, "bridge", null);
    }

    /**
     * 删除网络
     */
    public void removeNetwork(String networkIdOrName) {
        execToStringSilently(dockerCmd("network", "rm", networkIdOrName));
    }

    /**
     * 连接容器到网络
     */
    public void connectContainerToNetwork(String networkIdOrName, String containerIdOrName) {
        execToStringSilently(dockerCmd("network", "connect", networkIdOrName, containerIdOrName));
    }

    /**
     * 断开容器与网络的连接
     */
    public void disconnectContainerFromNetwork(String networkIdOrName, String containerIdOrName) {
        execToStringSilently(dockerCmd("network", "disconnect", networkIdOrName, containerIdOrName));
    }

    /**
     * 获取网络详细信息
     */
    public NetworkDTO inspectNetwork(String networkIdOrName) {
        String output = execToString(dockerCmd("network", "inspect", networkIdOrName));
        if (StringUtil.isBlank(output)) {
            return null;
        }
        JsonArray array = JsonUtil.parseArray(output);
        if (array.size() == 0) {
            return null;
        }
        JsonObject obj = array.getJsonObject(0);
        NetworkDTO dto = new NetworkDTO();
        dto.setId(getJsonString(obj, "Id"));
        dto.setName(getJsonString(obj, "Name"));
        dto.setDriver(getJsonString(obj, "Driver"));
        dto.setScope(getJsonString(obj, "Scope"));
        if (obj.containsKey("IPAM")) {
            JsonObject ipam = obj.getJsonObject("IPAM");
            if (ipam.containsKey("Config")) {
                JsonArray configs = ipam.getJsonArray("Config");
                if (configs.size() > 0) {
                    JsonObject config = configs.getJsonObject(0);
                    dto.setSubnet(getJsonString(config, "Subnet"));
                    dto.setGateway(getJsonString(config, "Gateway"));
                }
            }
        }
        return dto;
    }

    // ==================== 卷操作 ====================

    /**
     * 列出所有卷
     */
    public List<VolumeDTO> listVolumes() {
        String output = execToString(dockerCmd("volume", "ls", "--format", "{{json .}}"));
        List<VolumeDTO> list = new ArrayList<>();
        if (StringUtil.isBlank(output)) {
            return list;
        }
        for (String line : output.split("\n")) {
            if (StringUtil.isBlank(line)) {
                continue;
            }
            JsonObject obj = JsonUtil.parseObject(line);
            VolumeDTO dto = new VolumeDTO();
            dto.setName(getJsonString(obj, "Name"));
            dto.setDriver(getJsonString(obj, "Driver"));
            dto.setMountpoint(getJsonString(obj, "Mountpoint"));
            dto.setScope(getJsonString(obj, "Scope"));
            list.add(dto);
        }
        return list;
    }

    /**
     * 创建卷
     */
    public VolumeDTO createVolume(String name, String driver) {
        String[] cmd = dockerCmd("volume", "create", "--driver", driver, name);
        execToStringSilently(cmd);
        return inspectVolume(name);
    }

    /**
     * 创建本地卷
     */
    public VolumeDTO createLocalVolume(String name) {
        return createVolume(name, "local");
    }

    /**
     * 删除卷
     */
    public void removeVolume(String volumeName) {
        execToStringSilently(dockerCmd("volume", "rm", volumeName));
    }

    /**
     * 获取卷详细信息
     */
    public VolumeDTO inspectVolume(String volumeName) {
        String output = execToString(dockerCmd("volume", "inspect", volumeName));
        if (StringUtil.isBlank(output)) {
            return null;
        }
        JsonArray array = JsonUtil.parseArray(output);
        if (array.size() == 0) {
            return null;
        }
        JsonObject obj = array.getJsonObject(0);
        VolumeDTO dto = new VolumeDTO();
        dto.setName(getJsonString(obj, "Name"));
        dto.setDriver(getJsonString(obj, "Driver"));
        dto.setMountpoint(getJsonString(obj, "Mountpoint"));
        dto.setScope(getJsonString(obj, "Scope"));
        dto.setCreated(getJsonString(obj, "CreatedAt"));
        return dto;
    }

    /**
     * 清理未使用卷
     */
    public void pruneVolumes() {
        execToStringSilently(dockerCmd("volume", "prune", "-f"));
    }

    // ==================== 系统操作 ====================

    /**
     * 获取 Docker 版本
     */
    public String getVersion() {
        String output = execToString(dockerCmd("version", "--format", "{{json .}}"));
        if (StringUtil.isBlank(output)) {
            return null;
        }
        JsonObject obj = JsonUtil.parseObject(output);
        return getJsonString(obj, "Server", "Version");
    }

    /**
     * 获取 Docker 系统信息
     */
    public String getInfo() {
        return execToString(dockerCmd("info", "--format", "{{json .}}"));
    }

    /**
     * 检查 docker 是否可用
     */
    public boolean isDockerAvailable() {
        return execExitCode(dockerCmd("version")) == 0;
    }

    /**
     * 清理构建缓存
     */
    public void pruneBuildCache() {
        execToStringSilently(dockerCmd("builder", "prune", "-f"));
    }

    /**
     * 清理所有未使用资源
     */
    public void pruneAll() {
        execToStringSilently(dockerCmd("system", "prune", "-f", "--volumes"));
    }

    // ==================== Compose 操作 ====================

    /**
     * 启动 compose 服务
     */
    public void composeUp(String composeFile, String projectName) {
        execToStringSilently(composeCmd(composeFile, projectName, "up", "-d"));
    }

    /**
     * 停止 compose 服务
     */
    public void composeDown(String composeFile, String projectName) {
        execToStringSilently(composeCmd(composeFile, projectName, "down"));
    }

    /**
     * 查看 compose 服务状态
     */
    public String composePs(String composeFile, String projectName) {
        return execToString(composeCmd(composeFile, projectName, "ps"));
    }

    private String[] composeCmd(String composeFile, String projectName, String... tail) {
        List<String> args = new ArrayList<>(Arrays.asList("compose", "-f", composeFile));
        if (StringUtil.isNotBlank(projectName)) {
            args.add("-p");
            args.add(projectName);
        }
        args.addAll(Arrays.asList(tail));
        return dockerCmd(args.toArray(new String[0]));
    }

    // ==================== 工具方法 ====================

    private String getJsonString(JsonObject obj, String... keys) {
        JsonObject current = obj;
        for (int i = 0; i < keys.length - 1; i++) {
            if (!current.containsKey(keys[i]) || current.get(keys[i]) == null) {
                return null;
            }
            current = current.getJsonObject(keys[i]);
        }
        String lastKey = keys[keys.length - 1];
        if (!current.containsKey(lastKey) || current.get(lastKey) == null) {
            return null;
        }
        Object v = current.get(lastKey); return v == null ? null : String.valueOf(v);
    }

    private double parsePercent(String str) {
        if (str == null || str.isEmpty()) {
            return 0;
        }
        try {
            return Double.parseDouble(str.replace("%", "").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private long parseSize(String str) {
        if (str == null || str.trim().isEmpty()) {
            return 0;
        }
        String normalized = str.trim().toUpperCase(Locale.ROOT);
        Matcher matcher = SIZE_PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            return 0;
        }
        String unit = matcher.group(2);
        if (unit.isEmpty()) {
            return 0;
        }
        double number;
        try {
            number = Double.parseDouble(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
        switch (unit) {
            case "B":
                return (long) number;
            case "K":
            case "KB":
            case "KIB":
                return (long) (number * 1024L);
            case "M":
            case "MB":
            case "MIB":
                return (long) (number * 1024L * 1024L);
            case "G":
            case "GB":
            case "GIB":
                return (long) (number * 1024L * 1024L * 1024L);
            case "T":
            case "TB":
            case "TIB":
                return (long) (number * 1024L * 1024L * 1024L * 1024L);
            default:
                return 0;
        }
    }

    // ==================== 资源统计 DTO ====================

    /**
     * 容器资源使用统计
     * <p>
     * 用于封装容器的 CPU、内存、网络、磁盘使用情况
     */
    public static class StatsDTO {
        private double cpuPercent;
        private double memoryPercent;
        private long memoryUsage;
        private long memoryLimit;
        private long networkRx;
        private long networkTx;
        private long blockRead;
        private long blockWrite;

        /**
         * getCpuPercent方法。
         *
         * @return double类型返回值
         */
        public double getCpuPercent() {
            return cpuPercent;
        }

        /**
         * setCpuPercent方法。
         * * @param cpuPercent double类型参数
         */
        public void setCpuPercent(double cpuPercent) {
            this.cpuPercent = cpuPercent;
        }

        /**
         * getMemoryPercent方法。
         *
         * @return double类型返回值
         */
        public double getMemoryPercent() {
            return memoryPercent;
        }

        /**
         * setMemoryPercent方法。
         * * @param memoryPercent double类型参数
         */
        public void setMemoryPercent(double memoryPercent) {
            this.memoryPercent = memoryPercent;
        }

        /**
         * getMemoryUsage方法。
         *
         * @return long类型返回值
         */
        public long getMemoryUsage() {
            return memoryUsage;
        }

        /**
         * setMemoryUsage方法。
         * * @param memoryUsage long类型参数
         */
        public void setMemoryUsage(long memoryUsage) {
            this.memoryUsage = memoryUsage;
        }

        /**
         * getMemoryLimit方法。
         *
         * @return long类型返回值
         */
        public long getMemoryLimit() {
            return memoryLimit;
        }

        /**
         * setMemoryLimit方法。
         * * @param memoryLimit long类型参数
         */
        public void setMemoryLimit(long memoryLimit) {
            this.memoryLimit = memoryLimit;
        }

        /**
         * getNetworkRx方法。
         *
         * @return long类型返回值
         */
        public long getNetworkRx() {
            return networkRx;
        }

        /**
         * setNetworkRx方法。
         * * @param networkRx long类型参数
         */
        public void setNetworkRx(long networkRx) {
            this.networkRx = networkRx;
        }

        /**
         * getNetworkTx方法。
         *
         * @return long类型返回值
         */
        public long getNetworkTx() {
            return networkTx;
        }

        /**
         * setNetworkTx方法。
         * * @param networkTx long类型参数
         */
        public void setNetworkTx(long networkTx) {
            this.networkTx = networkTx;
        }

        /**
         * getBlockRead方法。
         *
         * @return long类型返回值
         */
        public long getBlockRead() {
            return blockRead;
        }

        /**
         * setBlockRead方法。
         * * @param blockRead long类型参数
         */
        public void setBlockRead(long blockRead) {
            this.blockRead = blockRead;
        }

        /**
         * getBlockWrite方法。
         *
         * @return long类型返回值
         */
        public long getBlockWrite() {
            return blockWrite;
        }

        /**
         * setBlockWrite方法。
         * * @param blockWrite long类型参数
         */
        public void setBlockWrite(long blockWrite) {
            this.blockWrite = blockWrite;
        }

        /**
         * getNetworkRxFmt方法。
         *
         * @return String类型返回值
         */
        public String getNetworkRxFmt() {
            return formatSize(networkRx);
        }

        /**
         * getNetworkTxFmt方法。
         *
         * @return String类型返回值
         */
        public String getNetworkTxFmt() {
            return formatSize(networkTx);
        }

        /**
         * getBlockReadFmt方法。
         *
         * @return String类型返回值
         */
        public String getBlockReadFmt() {
            return formatSize(blockRead);
        }

        /**
         * getBlockWriteFmt方法。
         *
         * @return String类型返回值
         */
        public String getBlockWriteFmt() {
            return formatSize(blockWrite);
        }

        private String formatSize(long size) {
            if (size >= 1024 * 1024 * 1024) {
                return String.format("%.2fGB", size / (1024.0 * 1024 * 1024));
            } else if (size >= 1024 * 1024) {
                return String.format("%.2fMB", size / (1024.0 * 1024));
            } else if (size >= 1024) {
                return String.format("%.2fKB", size / 1024.0);
            }
            return size + "B";
        }
    }
}
