package com.leyutek.nibpmonitor.report;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure PDF pagination planner, independent of android.graphics. The renderer
 * follows the returned page plans exactly: intro/assessment only on page one,
 * a repeated table header for continued measurement rows, alarm rows that may
 * fill the remainder of the last detail page, and the disclaimer last.
 *
 * <p>The default geometry is A4 portrait at 72-dpi PDF points.
 */
public final class ReportPagination {
    public static final int PAGE_WIDTH = 595;
    public static final int PAGE_HEIGHT = 842;
    public static final int CONTENT_TOP = 62;
    public static final int CONTENT_BOTTOM = 790;
    public static final int INTRO_HEIGHT = 374;
    /** Multi-day intro adds one daily-overview line below the title information. */
    public static final int RANGE_INTRO_HEIGHT = 386;
    public static final int DETAIL_HEADING_HEIGHT = 18;
    public static final int DETAIL_HEADER_HEIGHT = 20;
    public static final int DETAIL_ROW_HEIGHT = 24;
    public static final int SECTION_GAP = 10;
    public static final int ALARM_HEADING_HEIGHT = 18;
    public static final int ALARM_HEADER_HEIGHT = 20;
    public static final int ALARM_ROW_HEIGHT = 28;
    public static final int DISCLAIMER_HEIGHT = 40;

    private ReportPagination() {
    }

    /** Returns the default A4 geometry used by the real PDF renderer. */
    public static Layout a4Layout() {
        return new Layout(CONTENT_TOP, CONTENT_BOTTOM, INTRO_HEIGHT,
                DETAIL_HEADING_HEIGHT, DETAIL_HEADER_HEIGHT, DETAIL_ROW_HEIGHT, SECTION_GAP,
                ALARM_HEADING_HEIGHT, ALARM_HEADER_HEIGHT, ALARM_ROW_HEIGHT, DISCLAIMER_HEIGHT);
    }

    /** A4 layout for a multi-day report with title + range + daily overview. */
    public static Layout a4RangeLayout() {
        return new Layout(CONTENT_TOP, CONTENT_BOTTOM, RANGE_INTRO_HEIGHT,
                DETAIL_HEADING_HEIGHT, DETAIL_HEADER_HEIGHT, DETAIL_ROW_HEIGHT, SECTION_GAP,
                ALARM_HEADING_HEIGHT, ALARM_HEADER_HEIGHT, ALARM_ROW_HEIGHT, DISCLAIMER_HEIGHT);
    }

    /**
     * Plans all pages. {@code measurementRowCount} must be positive (an empty
     * day never produces a report). A zero alarm count still reserves one
     * display line for the "no alarms" message, so alarmRowCount in the plan is
     * the original count while page ranges address display rows.
     */
    public static Plan plan(int measurementRowCount, int alarmRowCount, Layout layout) {
        if (measurementRowCount <= 0) {
            throw new IllegalArgumentException("measurementRowCount must be > 0");
        }
        if (alarmRowCount < 0) throw new IllegalArgumentException("alarmRowCount must be >= 0");
        if (layout == null) throw new IllegalArgumentException("layout == null");
        int displayAlarmRows = Math.max(1, alarmRowCount);
        int bottom = layout.contentBottom;
        List<MutablePage> pages = new ArrayList<MutablePage>();
        MutablePage current = new MutablePage(1);
        current.frontMatter = true;
        pages.add(current);
        int y = layout.contentTop + layout.introHeight;

        int row = 0;
        while (row < measurementRowCount) {
            int needed = layout.detailHeadingHeight + layout.detailHeaderHeight
                    + layout.detailRowHeight;
            if (current == null || y + needed > bottom || current.detailEnd > 0) {
                // current.detailEnd > 0 is never reached with rows remaining:
                // the fill loop below only ends when the next row cannot fit.
                // The condition is kept defensive for clarity.
                if (y + needed > bottom) {
                    current = new MutablePage(pages.size() + 1);
                    pages.add(current);
                    y = layout.contentTop;
                }
            }
            current.hasDetailsHeading = true;
            current.detailStart = row;
            y += layout.detailHeadingHeight + layout.detailHeaderHeight;
            while (row < measurementRowCount && y + layout.detailRowHeight <= bottom) {
                row++;
                y += layout.detailRowHeight;
            }
            current.detailEnd = row;
        }

        int alarmRow = 0;
        while (alarmRow < displayAlarmRows) {
            int needed = layout.alarmHeadingHeight + layout.alarmHeaderHeight
                    + layout.alarmRowHeight;
            if (alarmRow == 0) {
                if (y + layout.sectionGap + needed > bottom) {
                    current = new MutablePage(pages.size() + 1);
                    pages.add(current);
                    y = layout.contentTop;
                } else {
                    y += layout.sectionGap;
                    current.gapBeforeAlarms = true;
                }
            } else {
                current = new MutablePage(pages.size() + 1);
                pages.add(current);
                y = layout.contentTop;
            }
            current.hasAlarmsHeading = true;
            current.alarmStart = alarmRow;
            y += layout.alarmHeadingHeight + layout.alarmHeaderHeight;
            while (alarmRow < displayAlarmRows && y + layout.alarmRowHeight <= bottom) {
                alarmRow++;
                y += layout.alarmRowHeight;
            }
            current.alarmEnd = alarmRow;
        }

        if (y + layout.sectionGap + layout.disclaimerHeight > bottom) {
            current = new MutablePage(pages.size() + 1);
            pages.add(current);
            current.hasDisclaimer = true;
        } else {
            y += layout.sectionGap;
            current.gapBeforeDisclaimer = true;
            current.hasDisclaimer = true;
        }

        List<PagePlan> plans = new ArrayList<PagePlan>();
        for (MutablePage page : pages) plans.add(page.build());
        return new Plan(plans, measurementRowCount, alarmRowCount, displayAlarmRows);
    }

    /** Immutable geometry/height inputs for the planner. */
    public static final class Layout {
        private final int contentTop;
        private final int contentBottom;
        private final int introHeight;
        private final int detailHeadingHeight;
        private final int detailHeaderHeight;
        private final int detailRowHeight;
        private final int sectionGap;
        private final int alarmHeadingHeight;
        private final int alarmHeaderHeight;
        private final int alarmRowHeight;
        private final int disclaimerHeight;

        public Layout(int contentTop, int contentBottom, int introHeight,
                      int detailHeadingHeight, int detailHeaderHeight, int detailRowHeight,
                      int sectionGap, int alarmHeadingHeight, int alarmHeaderHeight,
                      int alarmRowHeight, int disclaimerHeight) {
            this.contentTop = contentTop;
            this.contentBottom = contentBottom;
            this.introHeight = introHeight;
            this.detailHeadingHeight = detailHeadingHeight;
            this.detailHeaderHeight = detailHeaderHeight;
            this.detailRowHeight = detailRowHeight;
            this.sectionGap = sectionGap;
            this.alarmHeadingHeight = alarmHeadingHeight;
            this.alarmHeaderHeight = alarmHeaderHeight;
            this.alarmRowHeight = alarmRowHeight;
            this.disclaimerHeight = disclaimerHeight;
        }

        public int getContentTop() { return contentTop; }
        public int getContentBottom() { return contentBottom; }
        public int getIntroHeight() { return introHeight; }
        public int getDetailHeadingHeight() { return detailHeadingHeight; }
        public int getDetailHeaderHeight() { return detailHeaderHeight; }
        public int getDetailRowHeight() { return detailRowHeight; }
        public int getSectionGap() { return sectionGap; }
        public int getAlarmHeadingHeight() { return alarmHeadingHeight; }
        public int getAlarmHeaderHeight() { return alarmHeaderHeight; }
        public int getAlarmRowHeight() { return alarmRowHeight; }
        public int getDisclaimerHeight() { return disclaimerHeight; }
    }

    /** One planned page: which row ranges and sections it contains. */
    public static final class PagePlan {
        private final int pageNumber;
        private final boolean frontMatter;
        private final boolean hasDetailsHeading;
        private final int detailStart;
        private final int detailEnd;
        private final boolean hasAlarmsHeading;
        private final int alarmStart;
        private final int alarmEnd;
        private final boolean gapBeforeAlarms;
        private final boolean hasDisclaimer;
        private final boolean gapBeforeDisclaimer;

        private PagePlan(MutablePage p) {
            this.pageNumber = p.pageNumber;
            this.frontMatter = p.frontMatter;
            this.hasDetailsHeading = p.hasDetailsHeading;
            this.detailStart = p.detailStart;
            this.detailEnd = p.detailEnd;
            this.hasAlarmsHeading = p.hasAlarmsHeading;
            this.alarmStart = p.alarmStart;
            this.alarmEnd = p.alarmEnd;
            this.gapBeforeAlarms = p.gapBeforeAlarms;
            this.hasDisclaimer = p.hasDisclaimer;
            this.gapBeforeDisclaimer = p.gapBeforeDisclaimer;
        }

        public int getPageNumber() { return pageNumber; }
        public boolean hasFrontMatter() { return frontMatter; }
        public boolean hasDetailsHeading() { return hasDetailsHeading; }
        public int getDetailStart() { return detailStart; }
        public int getDetailEnd() { return detailEnd; }
        public boolean hasAlarmsHeading() { return hasAlarmsHeading; }
        public int getAlarmStart() { return alarmStart; }
        public int getAlarmEnd() { return alarmEnd; }
        public boolean hasGapBeforeAlarms() { return gapBeforeAlarms; }
        public boolean hasDisclaimer() { return hasDisclaimer; }
        public boolean hasGapBeforeDisclaimer() { return gapBeforeDisclaimer; }
    }

    /** Complete plan with sequential page numbers and total page count. */
    public static final class Plan {
        private final List<PagePlan> pages;
        private final int measurementRowCount;
        private final int alarmRowCount;
        private final int alarmDisplayRowCount;

        private Plan(List<PagePlan> pages, int measurementRowCount, int alarmRowCount,
                     int alarmDisplayRowCount) {
            this.pages = Collections.unmodifiableList(new ArrayList<PagePlan>(pages));
            this.measurementRowCount = measurementRowCount;
            this.alarmRowCount = alarmRowCount;
            this.alarmDisplayRowCount = alarmDisplayRowCount;
        }

        public List<PagePlan> getPages() { return pages; }
        public int getTotalPages() { return pages.size(); }
        public int getMeasurementRowCount() { return measurementRowCount; }
        public int getAlarmRowCount() { return alarmRowCount; }
        public int getAlarmDisplayRowCount() { return alarmDisplayRowCount; }
    }

    private static final class MutablePage {
        final int pageNumber;
        boolean frontMatter;
        boolean hasDetailsHeading;
        int detailStart;
        int detailEnd;
        boolean hasAlarmsHeading;
        int alarmStart;
        int alarmEnd;
        boolean gapBeforeAlarms;
        boolean hasDisclaimer;
        boolean gapBeforeDisclaimer;

        MutablePage(int pageNumber) {
            this.pageNumber = pageNumber;
        }

        PagePlan build() {
            return new PagePlan(this);
        }
    }
}
