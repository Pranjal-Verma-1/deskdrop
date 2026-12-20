package com.deskdrop.organization;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

@Document("organizations")
public class Organization {
    @MongoId(FieldType.OBJECT_ID) @JsonProperty("_id")
    private String id;
    private String name;
    @Indexed(unique = true)
    private String slug;
    @Indexed
    @Field(targetType = FieldType.OBJECT_ID)
    private String owner;
    private String plan = "FREE";
    @Indexed
    private String status = "ACTIVE";
    private Settings settings = new Settings();
    @CreatedDate private Instant createdAt;
    @LastModifiedDate private Instant updatedAt;

    public static class Settings {
        private String timezone = "UTC";
        private Integer bookingGraceMinutes = 15;
        private Integer maxBookingDurationHours = 8;
        private Boolean allowGuestBookings = false;
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
        public Integer getBookingGraceMinutes() { return bookingGraceMinutes; }
        public void setBookingGraceMinutes(Integer value) { this.bookingGraceMinutes = value; }
        public Integer getMaxBookingDurationHours() { return maxBookingDurationHours; }
        public void setMaxBookingDurationHours(Integer value) { this.maxBookingDurationHours = value; }
        public Boolean getAllowGuestBookings() { return allowGuestBookings; }
        public void setAllowGuestBookings(Boolean value) { this.allowGuestBookings = value; }
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getPlan() { return plan; }
    public void setPlan(String plan) { this.plan = plan; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Settings getSettings() { return settings; }
    public void setSettings(Settings settings) { this.settings = settings; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
