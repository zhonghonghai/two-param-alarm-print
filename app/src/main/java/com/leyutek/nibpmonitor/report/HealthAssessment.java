package com.leyutek.nibpmonitor.report;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable, rule-based assessment; it is health-management guidance, not a diagnosis. */
public final class HealthAssessment {
    public enum Level {
        NORMAL("正常"),
        ATTENTION("需关注"),
        RETEST("建议复测");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final Level level;
    private final String conclusion;
    private final String advice;
    private final List<String> reasons;

    public HealthAssessment(Level level, String conclusion, String advice, List<String> reasons) {
        if (level == null) throw new IllegalArgumentException("level == null");
        this.level = level;
        this.conclusion = conclusion == null ? "" : conclusion;
        this.advice = advice == null ? "" : advice;
        this.reasons = Collections.unmodifiableList(new ArrayList<String>(reasons));
    }

    public Level getLevel() { return level; }
    public String getConclusion() { return conclusion; }
    public String getAdvice() { return advice; }
    public List<String> getReasons() { return reasons; }
}
