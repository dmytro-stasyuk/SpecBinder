package dev.specbinder.reporter;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The report of one test class's run of a spec file: when it ran, for how long, the summary of every result, and
 * the specs the file holds, each with its own scenarios and Rules.
 */
@JsonPropertyOrder({
        "schemaVersion", "sourceFilePath", "testClass", "executedAt", "totalDurationMs", "summary", "specs"
})
public class FeatureReport {

    /**
     * Bumped to 10 when a report started listing the specs its file holds, each in an entry of {@code specs} with
     * its own display name, description, scenarios and Rules, instead of holding one spec's at the top.
     */
    public static final int SCHEMA_VERSION = 10;

    private int schemaVersion = SCHEMA_VERSION;
    private String sourceFilePath;
    private String testClass;
    private Instant executedAt;
    private long totalDurationMs;
    private Summary summary;
    private List<SpecReport> specs;

    public FeatureReport() {
        this.summary = new Summary();
        this.specs = new CopyOnWriteArrayList<>();
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(int schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getSourceFilePath() {
        return sourceFilePath;
    }

    public void setSourceFilePath(String sourceFilePath) {
        this.sourceFilePath = sourceFilePath;
    }

    public String getTestClass() {
        return testClass;
    }

    public void setTestClass(String testClass) {
        this.testClass = testClass;
    }

    public Instant getExecutedAt() {
        return executedAt;
    }

    public void setExecutedAt(Instant executedAt) {
        this.executedAt = executedAt;
    }

    public long getTotalDurationMs() {
        return totalDurationMs;
    }

    public void setTotalDurationMs(long totalDurationMs) {
        this.totalDurationMs = totalDurationMs;
    }

    public Summary getSummary() {
        return summary;
    }

    public void setSummary(Summary summary) {
        this.summary = summary;
    }

    public List<SpecReport> getSpecs() {
        return specs;
    }

    public void setSpecs(List<SpecReport> specs) {
        this.specs = specs == null ? null : new CopyOnWriteArrayList<>(specs);
    }
}
