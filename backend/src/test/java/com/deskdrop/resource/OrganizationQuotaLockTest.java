package com.deskdrop.resource;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrganizationQuotaLockTest {
    @Test
    void serializesOrganizationQuotaMutationsForOneOrganization() throws Exception {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(OrganizationQuotaLease.class))).thenAnswer(invocation -> {
            Update update = invocation.getArgument(1);
            Document set = update.getUpdateObject().get("$set", Document.class);
            OrganizationQuotaLease lease = new OrganizationQuotaLease();
            lease.setLockId(set.getString("lockId"));
            return lease;
        });
        OrganizationQuotaLock lock = new OrganizationQuotaLock(mongo);
        String organizationId = "507f1f77bcf86cd799439011";
        int workers = 6;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger maxInside = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < workers; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    start.await();
                    lock.withLock(organizationId, () -> {
                        int current = inside.incrementAndGet();
                        maxInside.accumulateAndGet(current, Math::max);
                        try {
                            Thread.sleep(15);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(interrupted);
                        } finally {
                            inside.decrementAndGet();
                        }
                        return null;
                    });
                    return null;
                });
            }
            List<Future<Void>> futures = new ArrayList<>();
            for (Callable<Void> task : tasks) futures.add(pool.submit(task));
            ready.await();
            start.countDown();
            for (Future<Void> future : futures) future.get();
            assertEquals(1, maxInside.get(), "same-organization quota mutations must not overlap");
        } finally {
            pool.shutdownNow();
        }
    }
}
