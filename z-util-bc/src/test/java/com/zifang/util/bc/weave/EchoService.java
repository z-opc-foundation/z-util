package com.zifang.util.bc.weave;

/**
 * 代理生成测试的目标类：覆盖普通返回 / 基本类型返回 / void / final / static。
 */
public class EchoService {

    public EchoService() {
    }

    public String echo(String x) {
        return "echo:" + x;
    }

    public int len(String s) {
        return s.length();
    }

    public void run() {
    }

    public final String stable() {
        return "stable";
    }

    public static String stat() {
        return "stat";
    }

    public String explode() {
        throw new IllegalStateException("boom");
    }

    /** 连续 case，编译为 tableswitch（pad 对齐依赖码内偏移） */
    public int grade(int score) {
        switch (score) {
            case 1:
                return 10;
            case 2:
                return 20;
            case 3:
                return 30;
            case 4:
                return 40;
            case 5:
                return 50;
            default:
                return -1;
        }
    }

    /** 稀疏 case，编译为 lookupswitch */
    public int sparse(int key) {
        switch (key) {
            case 1:
                return 1;
            case 1000:
                return 2;
            case 1000000:
                return 3;
            default:
                return 0;
        }
    }

    /** 异常表与行号表随头插平移 */
    public String guarded(String s) {
        try {
            return "ok:" + s.length();
        } catch (NullPointerException e) {
            return "npe";
        }
    }

    /** 回边跳转 */
    public int sum(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += i;
        }
        return total;
    }
}
