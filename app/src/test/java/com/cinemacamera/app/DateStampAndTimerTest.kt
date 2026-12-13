package com.cinemacamera.app

import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.DateStampFormat
import com.cinemacamera.domain.NoiseReductionLevel
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DateStampAndTimerTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, monthOneBased: Int, day: Int, hour: Int = 15, minute: Int = 45): Long {
        val cal = Calendar.getInstance(utc).apply {
            clear()
            set(year, monthOneBased - 1, day, hour, minute, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun defaultCaptureSettingsUseDdMmYyyyDateStampFormatAndLowDenoise() {
        val defaults = CaptureSettings()
        assertEquals(DateStampFormat.DD_MM_YYYY, defaults.dateStampFormat)
        assertEquals(NoiseReductionLevel.LOW, defaults.noiseReductionLevel)
    }

    @Test
    fun formatsAllFiveQuartzDateStampFormatsDeterministically() {
        val sampleTs = utcMillis(year = 1998, monthOneBased = 7, day = 5)

        assertEquals("05/07/1998", DateStampFormatter.format(sampleTs, DateStampFormat.DD_MM_YYYY, utc))
        assertEquals("05/07/98", DateStampFormatter.format(sampleTs, DateStampFormat.DD_MM_YY, utc))
        assertEquals("07/05/98", DateStampFormatter.format(sampleTs, DateStampFormat.MM_DD_YY, utc))
        assertEquals("1998/07/05", DateStampFormatter.format(sampleTs, DateStampFormat.YYYY_MM_DD, utc))
        assertEquals("05-JUL-1998", DateStampFormatter.format(sampleTs, DateStampFormat.DD_MONTH_YYYY, utc))
    }

    @Test
    fun parsesValidAndInvalidExifDateTimeStrings() {
        val parsed = DateStampFormatter.parseExifTimestampMs("2026:12:13 15:45:00", utc)
        assertNotNull(parsed)
        assertEquals("13/12/2026", DateStampFormatter.format(parsed!!, DateStampFormat.DD_MM_YYYY, utc))
        assertEquals("13-DEC-2026", DateStampFormatter.format(parsed, DateStampFormat.DD_MONTH_YYYY, utc))

        assertNull(DateStampFormatter.parseExifTimestampMs(null, utc))
        assertNull(DateStampFormatter.parseExifTimestampMs("", utc))
        assertNull(DateStampFormatter.parseExifTimestampMs("not-a-date", utc))
    }

    @Test
    fun formatsVideoRecordingElapsedTimeAsMinSec() {
        assertEquals("00:00", RecordingTimerFormatter.formatMinSec(-500L))
        assertEquals("00:00", RecordingTimerFormatter.formatMinSec(0L))
        assertEquals("00:00", RecordingTimerFormatter.formatMinSec(999L))
        assertEquals("00:14", RecordingTimerFormatter.formatMinSec(14_900L))
        assertEquals("02:05", RecordingTimerFormatter.formatMinSec(125_000L))
        assertEquals("61:01", RecordingTimerFormatter.formatMinSec(3_661_000L))
    }
}
