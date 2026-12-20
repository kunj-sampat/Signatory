package com.signatory.workspace;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "companies")
public class Company {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, unique = true, length = 120)
    private String slug;

    @Column(length = 100)
    private String industry;

    @Column(name = "default_currency", nullable = false, length = 3)
    private String defaultCurrency = "USD";

    @Column(name = "fiscal_year_start_month", nullable = false)
    private short fiscalYearStartMonth = 1;

    @Column(name = "default_notice_days", nullable = false)
    private int defaultNoticeDays = 30;

    @Column(name = "retention_days", nullable = false)
    private int retentionDays = 2555;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "feature_flags", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> featureFlags = Map.of(
            "aiAssistant", false, "webhooks", true, "templates", true, "bulkImport", true
    );

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getIndustry() { return industry; }
    public void setIndustry(String industry) { this.industry = industry; }
    public String getDefaultCurrency() { return defaultCurrency; }
    public void setDefaultCurrency(String defaultCurrency) { this.defaultCurrency = defaultCurrency; }
    public short getFiscalYearStartMonth() { return fiscalYearStartMonth; }
    public void setFiscalYearStartMonth(short fiscalYearStartMonth) { this.fiscalYearStartMonth = fiscalYearStartMonth; }
    public int getDefaultNoticeDays() { return defaultNoticeDays; }
    public void setDefaultNoticeDays(int defaultNoticeDays) { this.defaultNoticeDays = defaultNoticeDays; }
    public int getRetentionDays() { return retentionDays; }
    public void setRetentionDays(int retentionDays) { this.retentionDays = retentionDays; }
    public Map<String, Object> getFeatureFlags() { return featureFlags; }
    public void setFeatureFlags(Map<String, Object> featureFlags) { this.featureFlags = featureFlags; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
