package com.deskdrop.resource;

import com.deskdrop.api.ApiException;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Serializes organization quota mutations (resources and members) by organization. The local lock reduces
 * duplicate database traffic; the MongoDB lease is the cross-instance coordination mechanism.
 */
@Component
public class OrganizationQuotaLock {
    private final MongoTemplate mongo;
    private final ConcurrentHashMap<String, ReentrantLock> localLocks = new ConcurrentHashMap<>();

    public OrganizationQuotaLock(MongoTemplate mongo) { this.mongo = mongo; }

    public <T> T withLock(String organizationId, Supplier<T> action) {
        if (!ObjectId.isValid(organizationId)) throw ApiException.badRequest("Invalid organization ID format");
        ReentrantLock local = localLocks.computeIfAbsent(organizationId, ignored -> new ReentrantLock());
        boolean localAcquired = false;
        boolean leaseAcquired = false;
        String leaseId = UUID.randomUUID().toString();
        ObjectId orgObjectId = new ObjectId(organizationId);
        try {
            localAcquired = local.tryLock(10, TimeUnit.SECONDS);
            if (!localAcquired) throw ApiException.conflict("ORGANIZATION_QUOTA_BUSY", "Organization quota is busy. Please try again.");

            long deadline = System.currentTimeMillis() + 10_000;
            while (true) {
                try {
                    Instant now = Instant.now();
                    Criteria available = new Criteria().orOperator(
                            Criteria.where("expiresAt").lt(now), Criteria.where("expiresAt").exists(false));
                    Query query = Query.query(new Criteria().andOperator(
                            Criteria.where("_id").is(orgObjectId), available));
                    Update update = new Update().set("organizationId", orgObjectId)
                            .set("lockId", leaseId).set("expiresAt", now.plusSeconds(30));
                    OrganizationQuotaLease lease = mongo.findAndModify(query, update,
                            FindAndModifyOptions.options().upsert(true).returnNew(true), OrganizationQuotaLease.class);
                    if (lease != null && leaseId.equals(lease.getLockId())) {
                        leaseAcquired = true;
                        break;
                    }
                } catch (org.springframework.dao.DuplicateKeyException | com.mongodb.MongoWriteException busy) {
                    // An unexpired lease already owns this organization; retry until timeout.
                }
                if (System.currentTimeMillis() >= deadline)
                    throw ApiException.conflict("ORGANIZATION_QUOTA_BUSY", "Organization quota is busy. Please retry shortly.");
                Thread.sleep(100);
            }
            return action.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw ApiException.conflict("ORGANIZATION_QUOTA_BUSY", "Organization quota operation was interrupted.");
        } finally {
            if (leaseAcquired) {
                try {
                    mongo.remove(Query.query(Criteria.where("_id").is(orgObjectId).and("lockId").is(leaseId)),
                            OrganizationQuotaLease.class);
                } catch (RuntimeException ignored) { /* lease expires automatically if cleanup fails */ }
            }
            if (localAcquired) local.unlock();
            if (!local.hasQueuedThreads()) localLocks.remove(organizationId, local);
        }
    }
}
