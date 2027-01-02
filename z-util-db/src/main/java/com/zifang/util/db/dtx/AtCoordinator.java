package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.List;

/**
 * AT 模式协调器：按顺序 apply，失败时逆序 undo 已生效动作（基于事务日志的补偿）。
 */
public class AtCoordinator {

    public AtResult execute(AtTransaction transaction) {
        if (transaction == null) {
            throw new IllegalArgumentException("transaction 不能为空");
        }
        List<String> applied = new ArrayList<>();
        List<String> undone = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        List<AtAction> appliedActions = new ArrayList<>();
        boolean failed = false;

        for (AtAction action : transaction.actions()) {
            try {
                action.apply();
                appliedActions.add(action);
                applied.add(action.name());
            } catch (RuntimeException | Error e) {
                errors.add(e);
                failed = true;
                break;
            }
        }

        if (failed) {
            for (int i = appliedActions.size() - 1; i >= 0; i--) {
                AtAction action = appliedActions.get(i);
                try {
                    action.undo();
                    undone.add(action.name());
                } catch (RuntimeException | Error e) {
                    errors.add(e);
                }
            }
        }
        return new AtResult(!failed, applied, undone, errors);
    }
}
