package com.logisights.common;

import io.quarkus.logging.Log;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import org.eclipse.microprofile.context.ManagedExecutor;
import org.eclipse.microprofile.context.ThreadContext;

/**
 * Runs work that reaches outside the database (email, SMS, other services) in the
 * background, and only once the surrounding transaction has committed. A rolled back
 * request therefore never tells anyone about something that did not happen, and a slow
 * provider never holds a database connection open. Failures are logged, not thrown.
 */
@ApplicationScoped
public class AfterCommit {

    @Inject
    TransactionSynchronizationRegistry transactions;

    private ManagedExecutor executor;

    @PostConstruct
    void start() {
        executor = ManagedExecutor.builder()
                .propagated()
                .cleared(ThreadContext.ALL_REMAINING)
                .build();
    }

    @PreDestroy
    void stop() {
        executor.shutdown();
    }

    public void run(String description, Runnable work) {
        if (transactions.getTransactionStatus() == Status.STATUS_NO_TRANSACTION) {
            submit(description, work);
            return;
        }
        transactions.registerInterposedSynchronization(new Synchronization() {
            @Override
            public void beforeCompletion() {
                // Nothing to do until the outcome is known.
            }

            @Override
            public void afterCompletion(int status) {
                if (status == Status.STATUS_COMMITTED) {
                    submit(description, work);
                }
            }
        });
    }

    private void submit(String description, Runnable work) {
        executor.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                Log.error("Background work failed: " + description, e);
            }
        });
    }
}
