package com.activitytracker.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Calendar;

public class DateTimeUtilTest {

    @Test
    public void parseTime_parsesStandard12HourAmPmFormats() {
        Calendar morning = DateTimeUtil.parseTime("8:30 AM");
        assertNotNull(morning);
        assertEquals(8, morning.get(Calendar.HOUR_OF_DAY));
        assertEquals(30, morning.get(Calendar.MINUTE));

        Calendar midnight = DateTimeUtil.parseTime("12:00 AM");
        assertNotNull(midnight);
        assertEquals(0, midnight.get(Calendar.HOUR_OF_DAY));
        assertEquals(0, midnight.get(Calendar.MINUTE));

        Calendar noon = DateTimeUtil.parseTime("12:00 PM");
        assertNotNull(noon);
        assertEquals(12, noon.get(Calendar.HOUR_OF_DAY));
        assertEquals(0, noon.get(Calendar.MINUTE));

        Calendar evening = DateTimeUtil.parseTime("11:45 PM");
        assertNotNull(evening);
        assertEquals(23, evening.get(Calendar.HOUR_OF_DAY));
        assertEquals(45, evening.get(Calendar.MINUTE));
    }

    @Test
    public void parseTime_roundTripsWithFormatTime() {
        int[][] samples = new int[][] {
                {0, 0}, {0, 5}, {7, 15}, {12, 0}, {12, 30}, {13, 5}, {23, 59}
        };
        for (int[] sample : samples) {
            String formatted = DateTimeUtil.formatTime(sample[0], sample[1]);
            Calendar parsed = DateTimeUtil.parseTime(formatted);
            assertNotNull("Expected non-null for " + formatted, parsed);
            assertEquals(sample[0], parsed.get(Calendar.HOUR_OF_DAY));
            assertEquals(sample[1], parsed.get(Calendar.MINUTE));
        }
    }

    @Test
    public void parseTime_parses24HourFallbackFormat() {
        Calendar afternoon = DateTimeUtil.parseTime("14:35");
        assertNotNull(afternoon);
        assertEquals(14, afternoon.get(Calendar.HOUR_OF_DAY));
        assertEquals(35, afternoon.get(Calendar.MINUTE));

        Calendar early = DateTimeUtil.parseTime("00:05");
        assertNotNull(early);
        assertEquals(0, early.get(Calendar.HOUR_OF_DAY));
        assertEquals(5, early.get(Calendar.MINUTE));
    }

    @Test
    public void parseTime_returnsNullForEmptyOrInvalidValues() {
        assertNull(DateTimeUtil.parseTime(null));
        assertNull(DateTimeUtil.parseTime(""));
        assertNull(DateTimeUtil.parseTime("   "));
        assertNull(DateTimeUtil.parseTime("invalid"));
        assertNull(DateTimeUtil.parseTime("25:00"));
        assertNull(DateTimeUtil.parseTime("14:30 PM"));
        assertNull(DateTimeUtil.parseTime("8:75 AM"));
    }
}
