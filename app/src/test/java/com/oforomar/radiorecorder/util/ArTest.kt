package com.oforomar.radiorecorder.util

import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.bit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ArTest {

    @Test
    fun digitsAndNumConvertWesternDigitsToArabicIndic() {
        assertEquals("٢٠٢٦-١١-٣٠", Ar.digits("2026-11-30"))
        assertEquals("٤٥", Ar.num(45))
    }

    @Test
    fun timeFormatsMidnightNoonMorningAndEvening() {
        assertEquals("١٢:٠٠ ص", Ar.time(0, 0))
        assertEquals("٦:٠٥ ص", Ar.time(6, 5))
        assertEquals("١٢:٠٠ م", Ar.time(12, 0))
        assertEquals("٩:٠٥ م", Ar.time(21, 5))
    }

    @Test
    fun minutesAndDurationFollowArabicPluralRules() {
        assertEquals("دقيقة واحدة", Ar.minutes(1))
        assertEquals("دقيقتان", Ar.minutes(2))
        assertEquals("٥ دقائق", Ar.minutes(5))
        assertEquals("١٥ دقيقة", Ar.minutes(15))

        assertEquals("٤٨ دقيقة", Ar.duration(48))
        assertEquals("ساعة", Ar.duration(60))
        assertEquals("ساعة ونصف", Ar.duration(90))
        assertEquals("ساعتان", Ar.duration(120))
        assertEquals("ساعتان و١٥ دقيقة", Ar.duration(135))
        assertEquals("٣ ساعات", Ar.duration(180))
    }

    @Test
    fun daysFormatsAllNoneAndEgyptianWeekOrder() {
        assertEquals("كل يوم", Ar.days(ALL_DAYS))
        assertEquals("لا توجد أيام", Ar.days(0))
        val mask = DayOfWeek.FRIDAY.bit() or DayOfWeek.SATURDAY.bit()
        assertEquals("السبت، الجمعة", Ar.days(mask))
    }

    @Test
    fun relativeDayAndSizeFormatting() {
        val today = LocalDate.of(2026, 11, 30) // Monday
        assertEquals("اليوم", Ar.relativeDay(today, today))
        assertEquals("غداً", Ar.relativeDay(today.plusDays(1), today))
        assertEquals("الأربعاء", Ar.relativeDay(today.plusDays(2), today))

        assertEquals("أقل من ١ م.ب", Ar.size(512 * 1024L))
        assertEquals("٢ م.ب", Ar.size(2L * 1024 * 1024))
    }

    @Test
    fun dayCountFollowsArabicPluralRules() {
        assertEquals("يوم واحد", Ar.dayCount(1))
        assertEquals("يومان", Ar.dayCount(2))
        assertEquals("٧ أيام", Ar.dayCount(7))
        assertEquals("١٤ يوماً", Ar.dayCount(14))
    }

    @Test
    fun normalizeSearchStripsDiacriticsTatweelAndUnifiesArabicLetters() {
        assertEquals("القران الكريم", Ar.normalizeSearch("  القُرْآنُ الـكَـرِيمُ  "))
        assertEquals("اقروا القران", Ar.normalizeSearch("اقرؤا القرآن"))
        assertEquals("الاسلام والحياه", Ar.normalizeSearch("الإسلام والحياة"))
        assertEquals("الاسلام والحياه", Ar.normalizeSearch("الاسلام والحياه"))
        assertEquals("هدي وبييه ومسووليه", Ar.normalizeSearch("هدى وبيئة ومسؤولية"))
        assertEquals("ا ا ا ا ي ي ه و", Ar.normalizeSearch("أ إ آ ٱ ى ئ ة ؤ"))
        assertEquals("abc 123", Ar.normalizeSearch("  ABC\t\n123  "))
    }
}
