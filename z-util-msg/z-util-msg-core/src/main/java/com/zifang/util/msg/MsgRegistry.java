package com.zifang.util.msg;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 通道注册表：按名字注册/投递。实例通道（带各自配置）由消费方注册，
 * 注册表只持引用不建配置。
 */
public final class MsgRegistry {

    private static final Map<String, MsgChannel> CHANNELS = new ConcurrentHashMap<>();

    private MsgRegistry() {
    }

    public static void register(MsgChannel channel) {
        if (channel == null || channel.name() == null || channel.name().isEmpty()) {
            throw new MsgException("通道与通道名均不能为空");
        }
        CHANNELS.put(channel.name(), channel);
    }

    public static MsgChannel get(String name) {
        MsgChannel channel = CHANNELS.get(name);
        if (channel == null) {
            throw new MsgException("通道未注册: " + name + "（已注册: " + CHANNELS.keySet() + "）");
        }
        return channel;
    }

    public static boolean has(String name) {
        return CHANNELS.containsKey(name);
    }

    public static Set<String> names() {
        return CHANNELS.keySet();
    }

    public static MsgResult send(String channel, Msg message) {
        return get(channel).send(message);
    }
}
