package com.zifang.util.db.dtx;

import java.util.ArrayList;
import java.util.List;

/**
 * TCC 协调器：先顺序 Try 全部参与者，全部成功后顺序 Confirm；
 * 任一 Try 失败则逆序 Cancel 已 Try 通过的参与者。
 * <p>
 * Confirm/Cancel 失败不中断后续参与者，错误全部收集进结果。
 */
public class TccCoordinator {

    public TccResult execute(TccTransaction transaction) {
        if (transaction == null) {
            throw new IllegalArgumentException("transaction 不能为空");
        }
        List<String> tried = new ArrayList<>();
        List<String> confirmed = new ArrayList<>();
        List<String> cancelled = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        List<TccParticipant> triedParticipants = new ArrayList<>();
        boolean tryFailed = false;

        for (TccParticipant participant : transaction.participants()) {
            try {
                participant.action().tryAction();
                triedParticipants.add(participant);
                tried.add(participant.id());
            } catch (RuntimeException | Error e) {
                errors.add(e);
                tryFailed = true;
                break;
            }
        }

        if (!tryFailed) {
            boolean confirmFailed = false;
            for (TccParticipant participant : triedParticipants) {
                try {
                    participant.action().confirm();
                    confirmed.add(participant.id());
                } catch (RuntimeException | Error e) {
                    errors.add(e);
                    confirmFailed = true;
                }
            }
            return new TccResult(!confirmFailed, tried, confirmed, cancelled, errors);
        }

        for (int i = triedParticipants.size() - 1; i >= 0; i--) {
            TccParticipant participant = triedParticipants.get(i);
            try {
                participant.action().cancel();
                cancelled.add(participant.id());
            } catch (RuntimeException | Error e) {
                errors.add(e);
            }
        }
        return new TccResult(false, tried, confirmed, cancelled, errors);
    }
}
