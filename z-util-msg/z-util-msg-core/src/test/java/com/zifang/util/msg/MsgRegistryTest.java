package com.zifang.util.msg;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MsgRegistryTest {

    @Test
    public void registerAndSendByNames() {
        MsgRegistry.register(new MsgChannel() {
            @Override
            public String name() {
                return "echo";
            }

            @Override
            public MsgResult send(Msg message) {
                return MsgResult.ok(name());
            }
        });
        assertTrue(MsgRegistry.has("echo"));
        assertEquals(MsgResult.ok("echo").toString(), MsgRegistry.send("echo", Msg.create().content("hi")).toString());
        assertEquals(1, MsgRegistry.names().size());
    }

    @Test
    public void unregisteredChannelThrows() {
        MsgException e = assertThrows(MsgException.class, () -> MsgRegistry.send("nope", Msg.create().content("x")));
        assertTrue(e.getMessage().contains("通道未注册"));
    }

    @Test
    public void failCarriesErrorWithoutThrowing() {
        MsgRegistry.register(new MsgChannel() {
            @Override
            public String name() {
                return "broken";
            }

            @Override
            public MsgResult send(Msg message) {
                return MsgResult.fail(name(), "网关 502");
            }
        });
        MsgResult result = MsgRegistry.send("broken", Msg.create().content("x"));
        assertFalse(result.isSuccess());
        assertEquals("网关 502", result.getError());
        assertTrue(result.toString().contains("fail[broken]: 网关 502"));
    }

    @Test
    public void msgModelFields() {
        Msg msg = Msg.create().subject("t").content("c").to("a", "b").param("k", 1);
        assertEquals("t", msg.getSubject());
        assertEquals("c", msg.getContent());
        assertFalse(msg.isHtml());
        assertEquals(List.of("a", "b"), msg.getReceivers());
        assertEquals(1, msg.getParams().get("k"));
    }

    @Test
    public void nullChannelRejected() {
        MsgException e = assertThrows(MsgException.class, () -> MsgRegistry.register(null));
        assertTrue(e.getMessage().contains("不能为空"));
    }
}
