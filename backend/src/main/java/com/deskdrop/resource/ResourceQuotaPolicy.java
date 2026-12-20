package com.deskdrop.resource;

import com.deskdrop.api.ApiException;
import org.springframework.http.HttpStatus;

public final class ResourceQuotaPolicy {
    public static final long MAX_ACTIVE_RESOURCES = 10;

    private ResourceQuotaPolicy() {}

    public static void ensureCanAdd(long currentActiveResources) {
        if (currentActiveResources >= MAX_ACTIVE_RESOURCES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RESOURCE_LIMIT_EXCEEDED",
                    "Free plan limit reached: Maximum 10 active resources allowed per organization.");
        }
    }
}
