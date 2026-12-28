package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.util.DateRanges;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ReportFileStoreTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void fileNamesUseDateAndTimeAndNeverOverwriteSameSecondExports() throws Exception {
        File dir = temp.newFolder("reports");
        long day = DateRanges.fromPickerDate(2026, Calendar.NOVEMBER, 27);
        Calendar at = Calendar.getInstance();
        at.clear();
        at.set(2026, Calendar.NOVEMBER, 27, 15, 4, 5);
        long now = at.getTimeInMillis();
        String base = ReportFileNames.finalBase(day, now);
        assertEquals("report_2026-11-27_150405", base);

        File first = ReportFileStore.nextAvailableFile(dir, base);
        assertEquals("report_2026-11-27_150405.pdf", first.getName());
        assertTrue(first.createNewFile());
        File second = ReportFileStore.nextAvailableFile(dir, base);
        assertEquals("report_2026-11-27_150405_2.pdf", second.getName());
        assertTrue(second.createNewFile());
        File third = ReportFileStore.nextAvailableFile(dir, base);
        assertEquals("report_2026-11-27_150405_3.pdf", third.getName());
        assertTrue(third.createNewFile());
        assertEquals("report_2026-11-27_150405_4.pdf",
                ReportFileStore.nextAvailableFile(dir, base).getName());
    }

    @Test
    public void copyToUniquePreservesExistingFilesAndCopiesBytes() throws Exception {
        File dir = temp.newFolder("reports");
        File source = temp.newFile("preview_report_source.pdf");
        write(source, "first PDF bytes");

        File first = ReportFileStore.copyToUnique(source, dir, "report_2026-11-27_150405");
        File second = ReportFileStore.copyToUnique(source, dir, "report_2026-11-27_150405");
        assertEquals("report_2026-11-27_150405.pdf", first.getName());
        assertEquals("report_2026-11-27_150405_2.pdf", second.getName());
        assertEquals("first PDF bytes", read(first));
        assertEquals("first PDF bytes", read(second));

        write(source, "second PDF bytes");
        File third = ReportFileStore.copyToUnique(source, dir, "report_2026-11-27_150405");
        assertEquals("report_2026-11-27_150405_3.pdf", third.getName());
        assertEquals("first PDF bytes", read(first));
        assertEquals("second PDF bytes", read(third));
        assertTrue(first.exists() && second.exists() && third.exists());
    }

    @Test(expected = IOException.class)
    public void copyToUniqueFailsForMissingSource() throws Exception {
        File dir = temp.newFolder("reports");
        ReportFileStore.copyToUnique(new File(dir, "missing.pdf"), dir, "report_x");
    }

    @Test
    public void stalePreviewCleanupNeverDeletesFinalReportsOrFreshPreviews() throws Exception {
        File dir = temp.newFolder("reports");
        long now = 1_800_000_000_000L;
        long maxAge = 60_000L;
        File stalePreview = new File(dir, "preview_report_2026-11-27_old.pdf");
        File freshPreview = new File(dir, "preview_report_2026-11-27_fresh.pdf");
        File oldFinal = new File(dir, "report_2026-11-27_150405.pdf");
        File unrelated = new File(dir, "preview_report_2026-11-27_old.txt");
        assertTrue(stalePreview.createNewFile());
        assertTrue(freshPreview.createNewFile());
        assertTrue(oldFinal.createNewFile());
        assertTrue(unrelated.createNewFile());
        assertTrue(stalePreview.setLastModified(now - 5L * maxAge));
        assertTrue(oldFinal.setLastModified(now - 5L * maxAge));
        assertTrue(unrelated.setLastModified(now - 5L * maxAge));
        assertTrue(freshPreview.setLastModified(now - maxAge / 2L));

        assertEquals(1, ReportFileStore.deleteOldPreviews(dir, maxAge, now));
        assertFalse(stalePreview.exists());
        assertTrue(freshPreview.exists());
        assertTrue(oldFinal.exists());
        assertTrue(unrelated.exists());
        assertEquals(0, ReportFileStore.deleteOldPreviews(dir, maxAge, now));
    }

    @Test
    public void rangeBaseUsesBothInclusiveDatesWhileSingleDayKeepsLegacyName() {
        Calendar at = Calendar.getInstance();
        at.clear();
        at.set(2026, Calendar.NOVEMBER, 27, 15, 4, 5);
        long now = at.getTimeInMillis();
        long start = DateRanges.fromPickerDate(2026, Calendar.NOVEMBER, 24);
        long end = DateRanges.fromPickerDate(2026, Calendar.NOVEMBER, 27);
        assertEquals("report_2026-11-24_to_2026-11-27_150405",
                ReportFileNames.finalRangeBase(start, end, now));
        assertEquals("report_2026-11-24_150405",
                ReportFileNames.finalRangeBase(start, start, now));
    }

    private static void write(File file, String content) throws Exception {
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
