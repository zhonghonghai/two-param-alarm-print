package com.leyutek.nibpmonitor.report;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ReportPaginationTest {
    @Test
    public void shortReportFitsOnOnePageWithAllSectionsAndDisclaimer() {
        ReportPagination.Plan plan = ReportPagination.plan(3, 0, ReportPagination.a4Layout());
        assertEquals(1, plan.getTotalPages());
        assertEquals(3, plan.getMeasurementRowCount());
        assertEquals(0, plan.getAlarmRowCount());
        assertEquals(1, plan.getAlarmDisplayRowCount());
        ReportPagination.PagePlan page = plan.getPages().get(0);
        assertEquals(1, page.getPageNumber());
        assertTrue(page.hasFrontMatter());
        assertTrue(page.hasDetailsHeading());
        assertEquals(0, page.getDetailStart());
        assertEquals(3, page.getDetailEnd());
        assertTrue(page.hasAlarmsHeading());
        assertEquals(0, page.getAlarmStart());
        assertEquals(1, page.getAlarmEnd());
        assertTrue(page.hasGapBeforeAlarms());
        assertTrue(page.hasDisclaimer());
        assertTrue(page.hasGapBeforeDisclaimer());
        assertCoverage(plan, 3, 1);
    }

    @Test
    public void hundredRowsAndManyAlarmsPaginateWithoutLossOrDuplication() {
        ReportPagination.Plan plan = ReportPagination.plan(100, 35, ReportPagination.a4Layout());
        assertEquals(6, plan.getTotalPages());
        assertEquals(100, plan.getMeasurementRowCount());
        assertEquals(35, plan.getAlarmRowCount());
        assertCoverage(plan, 100, 35);

        List<ReportPagination.PagePlan> pages = plan.getPages();
        assertEquals(13, pages.get(0).getDetailEnd() - pages.get(0).getDetailStart());
        assertEquals(28, pages.get(1).getDetailEnd() - pages.get(1).getDetailStart());
        assertEquals(0, pages.get(0).getAlarmEnd() - pages.get(0).getAlarmStart());
        assertEquals(20, pages.get(4).getAlarmEnd() - pages.get(4).getAlarmStart());
        assertEquals(15, pages.get(5).getAlarmEnd() - pages.get(5).getAlarmStart());
        assertEquals(3, pages.get(4).getDetailEnd() - pages.get(4).getDetailStart());
        assertTrue(pages.get(1).getDetailStart() > 0);
        assertTrue(pages.get(5).getAlarmStart() > 0);
        assertFalse(pages.get(0).hasDisclaimer());
        assertTrue(pages.get(5).hasDisclaimer());
        assertTrue(pages.get(4).hasAlarmsHeading());
        assertTrue(pages.get(5).hasAlarmsHeading());
    }

    @Test
    public void veryLongAlarmListContinuesWithRepeatedHeadingAndLeavesDisclaimerLast() {
        ReportPagination.Plan plan = ReportPagination.plan(1, 60, ReportPagination.a4Layout());
        assertEquals(4, plan.getTotalPages());
        assertCoverage(plan, 1, 60);
        List<ReportPagination.PagePlan> pages = plan.getPages();
        assertEquals(8, pages.get(0).getAlarmEnd() - pages.get(0).getAlarmStart());
        assertEquals(24, pages.get(1).getAlarmEnd() - pages.get(1).getAlarmStart());
        assertTrue(pages.get(1).getAlarmStart() > 0);
        assertTrue(pages.get(3).hasDisclaimer());
        assertTrue(pages.get(0).hasGapBeforeAlarms()); // first page has details + gap
        assertFalse(pages.get(1).hasGapBeforeAlarms());
        assertFalse(pages.get(1).hasDetailsHeading());
    }

    @Test
    public void customLayoutGeometryIsHonoredByPurePlanner() {
        ReportPagination.Layout layout = new ReportPagination.Layout(
                20, 150, 20, 10, 10, 10, 5, 10, 10, 10, 20);
        ReportPagination.Plan plan = ReportPagination.plan(20, 5, layout);
        assertTrue(plan.getTotalPages() >= 3);
        assertCoverage(plan, 20, 5);
    }

    @Test
    public void rangeLayoutWithDailyGroupRowsPaginatesAllRowsAndTrailingSections() {
        ReportPagination.Layout layout = ReportPagination.a4RangeLayout();
        assertEquals(ReportPagination.RANGE_INTRO_HEIGHT, layout.getIntroHeight());
        // 100 measurement rows + 33 date-group rows, plus 48 alarm rows.
        ReportPagination.Plan plan = ReportPagination.plan(133, 48, layout);
        assertTrue(plan.getTotalPages() >= 8);
        assertEquals(12, plan.getPages().get(0).getDetailEnd()
                - plan.getPages().get(0).getDetailStart());
        assertCoverage(plan, 133, 48);
        assertTrue(plan.getPages().get(plan.getTotalPages() - 1).hasDisclaimer());
    }

    @Test(expected = IllegalArgumentException.class)
    public void noMeasurementRowsIsRejected() {
        ReportPagination.plan(0, 0, ReportPagination.a4Layout());
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeAlarmRowsIsRejected() {
        ReportPagination.plan(1, -1, ReportPagination.a4Layout());
    }

    private static void assertCoverage(ReportPagination.Plan plan, int expectedDetails,
                                       int expectedAlarmDisplayRows) {
        int nextDetail = 0;
        int nextAlarm = 0;
        int disclaimerPages = 0;
        List<ReportPagination.PagePlan> pages = plan.getPages();
        for (int i = 0; i < pages.size(); i++) {
            ReportPagination.PagePlan page = pages.get(i);
            assertEquals(i + 1, page.getPageNumber());
            assertEquals(i == 0, page.hasFrontMatter());
            if (page.hasDetailsHeading()) {
                assertTrue(page.getDetailEnd() > page.getDetailStart());
                assertEquals(nextDetail, page.getDetailStart());
                nextDetail = page.getDetailEnd();
            }
            if (page.hasAlarmsHeading()) {
                assertTrue(page.getAlarmEnd() > page.getAlarmStart());
                assertEquals(nextAlarm, page.getAlarmStart());
                nextAlarm = page.getAlarmEnd();
            }
            if (page.hasGapBeforeAlarms()) assertTrue(page.hasAlarmsHeading());
            if (page.hasDisclaimer()) {
                assertTrue(page.hasGapBeforeDisclaimer() || i > 0);
                disclaimerPages++;
                assertEquals(pages.size() - 1, i);
            }
            if (page.hasGapBeforeDisclaimer()) assertTrue(page.hasDisclaimer());
        }
        assertEquals(expectedDetails, nextDetail);
        assertEquals(Math.max(1, plan.getAlarmRowCount()), expectedAlarmDisplayRows);
        assertEquals(expectedAlarmDisplayRows, nextAlarm);
        assertEquals(1, disclaimerPages);
        assertTrue(pages.get(pages.size() - 1).hasDisclaimer());
    }
}
