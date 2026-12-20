package com.deskdrop.api;

import org.bson.types.ObjectId;

/** Validates client-supplied MongoDB document identifiers before repository access. */
public final class MongoIds {
    private MongoIds() {}

    public static String requireValid(String id, String label) {
        if (id == null || !ObjectId.isValid(id)) {
            throw ApiException.badRequest("Invalid " + label + " ID format");
        }
        return id;
    }
}
