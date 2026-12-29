package com.activitytracker.ui.config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ConfigFragmentCloudPushTest {

    @Test
    public void isManualCloudPushAvailable_onlyTrueWhenCloudSyncEnabledWithAccount() {
        assertFalse(ConfigFragment.isManualCloudPushAvailable(false, "user@example.com"));
        assertFalse(ConfigFragment.isManualCloudPushAvailable(false, ""));
        assertFalse(ConfigFragment.isManualCloudPushAvailable(false, null));

        assertFalse(ConfigFragment.isManualCloudPushAvailable(true, null));
        assertFalse(ConfigFragment.isManualCloudPushAvailable(true, ""));
        assertFalse(ConfigFragment.isManualCloudPushAvailable(true, "   "));

        assertTrue(ConfigFragment.isManualCloudPushAvailable(true, "user@example.com"));
    }
}
