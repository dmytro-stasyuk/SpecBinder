package dev.specbinder.reporter;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One spec of the file a report describes — a Feature, or one of its synonyms such as Ability — with the scenarios
 * written directly under it and its Rules.
 *
 * <p>A file holding one spec has one of these, identified by the test class that ran it. A file holding several has
 * one for each, in the file's order, each identified by the nested class its spec was generated into
 * ({@code …OrdersTest$Ability_2}).
 */
@JsonPropertyOrder({"id", "displayName", "description", "scenarios", "rules"})
public class SpecReport {

    private String id;
    private String displayName;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String description;
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<ScenarioNode> scenarios;
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<RuleReport> rules;

    public SpecReport() {
        this.scenarios = new CopyOnWriteArrayList<>();
        this.rules = new CopyOnWriteArrayList<>();
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<ScenarioNode> getScenarios() {
        return scenarios;
    }

    public void setScenarios(List<ScenarioNode> scenarios) {
        this.scenarios = scenarios == null ? null : new CopyOnWriteArrayList<>(scenarios);
    }

    public List<RuleReport> getRules() {
        return rules;
    }

    public void setRules(List<RuleReport> rules) {
        this.rules = rules == null ? null : new CopyOnWriteArrayList<>(rules);
    }
}
