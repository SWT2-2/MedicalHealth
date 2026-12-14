package com.neusoft.cloudclinic.common.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Runs side effects (remote calls, outbox dispatching) only after the surrounding database
 * transaction has committed. Remote writes executed before commit can leak state when the local
 * transaction rolls back, which is the root cause of several cross-service inconsistencies.
 */
public final class AfterCommitExecutor {

    private static final Logger log = LoggerFactory.getLogger(AfterCommitExecutor.class);

    private AfterCommitExecutor() {
    }

    public static void run(Runnable action) {
        if (action == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            safeRun(action);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                safeRun(action);
            }
        });
    }

    private static void safeRun(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            // The surrounding transaction already committed, so there is nothing to roll back.
            // Scheduled retry jobs remain responsible for the unfinished work.
            log.warn("After-commit action failed and will be retried by the scheduled sweeper", ex);
        }
    }
}
