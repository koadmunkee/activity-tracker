package com.activitytracker.util;

import java.text.ParseException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Date and time formatting helpers for meals and history.
 */
public class DateTimeUtil {
    private static final String DATE_FORMAT = "yyyy-MM-dd";
    private static final String DISPLAY_DATE_FORMAT = "EEE, MMM d, yyyy";
    private static final String TIME_FORMAT = "h:mm a";
    private static final String TIME_FORMAT_24H = "H:mm";

    public static String getTodayDateString() {
        SimpleDateFormat sdf = new SimpleDateFormat(DATE_FORMAT, Locale.US);
        return sdf.format(new Date());
    }

    public static String getCurrentTimeString() {
        SimpleDateFormat sdf = new SimpleDateFormat(TIME_FORMAT, Locale.US);
        return sdf.format(new Date());
    }

    public static String formatDisplayDate(String dateStr) {
        if (dateStr == null || dateStr.trim().isEmpty()) return "";
        try {
            SimpleDateFormat srcFormat = new SimpleDateFormat(DATE_FORMAT, Locale.US);
            Date date = srcFormat.parse(dateStr);
            if (date != null) {
                SimpleDateFormat destFormat = new SimpleDateFormat(DISPLAY_DATE_FORMAT, Locale.US);
                return destFormat.format(date);
            }
        } catch (ParseException ignored) {
        }
        return dateStr;
    }

    public static Calendar parseDate(String dateStr) {
        Calendar cal = Calendar.getInstance();
        if (dateStr == null || dateStr.trim().isEmpty()) return cal;
        try {
            SimpleDateFormat srcFormat = new SimpleDateFormat(DATE_FORMAT, Locale.US);
            Date date = srcFormat.parse(dateStr);
            if (date != null) {
                cal.setTime(date);
            }
        } catch (ParseException ignored) {
        }
        return cal;
    }

    public static String formatDate(int year, int monthOfYear, int dayOfMonth) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.YEAR, year);
        cal.set(Calendar.MONTH, monthOfYear);
        cal.set(Calendar.DAY_OF_MONTH, dayOfMonth);
        SimpleDateFormat sdf = new SimpleDateFormat(DATE_FORMAT, Locale.US);
        return sdf.format(cal.getTime());
    }

    public static String formatTime(int hourOfDay, int minute) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hourOfDay);
        cal.set(Calendar.MINUTE, minute);
        SimpleDateFormat sdf = new SimpleDateFormat(TIME_FORMAT, Locale.US);
        return sdf.format(cal.getTime());
    }

    /**
     * Parses a formatted time string (e.g. "8:30 AM" or "14:30") into a Calendar
     * with the parsed hour and minute, or returns null if empty or invalid.
     */
    public static Calendar parseTime(String timeStr) {
        if (timeStr == null) return null;
        String trimmed = timeStr.trim();
        if (trimmed.isEmpty()) return null;

        String[] patterns = new String[] { TIME_FORMAT, TIME_FORMAT_24H };
        for (String pattern : patterns) {
            SimpleDateFormat sdf = new SimpleDateFormat(pattern, Locale.US);
            sdf.setLenient(false);
            ParsePosition pos = new ParsePosition(0);
            Date parsed = sdf.parse(trimmed, pos);
            if (parsed != null && pos.getIndex() == trimmed.length()) {
                Calendar parsedCal = Calendar.getInstance();
                parsedCal.setTime(parsed);
                Calendar result = Calendar.getInstance();
                result.set(Calendar.HOUR_OF_DAY, parsedCal.get(Calendar.HOUR_OF_DAY));
                result.set(Calendar.MINUTE, parsedCal.get(Calendar.MINUTE));
                result.set(Calendar.SECOND, 0);
                result.set(Calendar.MILLISECOND, 0);
                return result;
            }
        }
        return null;
    }
}
