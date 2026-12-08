package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.calendar.CalendarItemCentury;
import io.goobi.viewer.model.calendar.CalendarItemWeek;

class CalendarBeanTest extends AbstractSolrEnabledTest {

    /**
     * @verifies return century from year
     * @see CalendarBean#getCentury
     */
    @Test
    void getCentury_shouldReturnCenturyFromYear() {

        CalendarBean bean = new CalendarBean();

        assertEquals(16, bean.getCentury(1535));
        assertEquals(10, bean.getCentury(900));
        assertEquals(1, bean.getCentury(34));
        assertEquals(-1, bean.getCentury(-35));
        assertEquals(-4, bean.getCentury(-333));
        assertEquals(-301, bean.getCentury(-30000));

    }

    /**
     * @verifies get all centuries
     * @see CalendarBean#getAllActiveCenturies
     */
    @Test
    void getAllActiveCenturies_shouldGetAllCenturies() throws PresentationException, IndexUnreachableException {
        CalendarBean bean = new CalendarBean();
        List<CalendarItemCentury> centuries = bean.getAllActiveCenturies();
        Assertions.assertTrue(centuries.size() > 0);
    }

    /**
     * @verifies add days before monday
     */
    @Test
    void addEmptyDays_shouldAddDaysBeforeMonday() {
        {
            LocalDate date = LocalDate.of(1569, 6, 1);
            assertEquals(DayOfWeek.SUNDAY, date.getDayOfWeek());
            CalendarItemWeek week = new CalendarItemWeek("week", 0, 0);
            CalendarBean.addEmptyDays(week, date);
            assertEquals(6, week.getDaysOfWeek().size());
        }
        {
            LocalDate date = LocalDate.of(1569, 1, 1);
            assertEquals(DayOfWeek.WEDNESDAY, date.getDayOfWeek());
            CalendarItemWeek week = new CalendarItemWeek("week", 0, 0);
            CalendarBean.addEmptyDays(week, date);
            assertEquals(2, week.getDaysOfWeek().size());
        }
        {
            LocalDate date = LocalDate.of(1569, 12, 1);
            assertEquals(DayOfWeek.MONDAY, date.getDayOfWeek());
            CalendarItemWeek week = new CalendarItemWeek("week", 0, 0);
            CalendarBean.addEmptyDays(week, date);
            assertEquals(0, week.getDaysOfWeek().size());
        }
    }

    /**
     * @see CalendarBean#getCenturyLabel(Integer,Locale)
     * @verifies format English ordinals
     */
    @Test
    void getCenturyLabel_shouldFormatEnglishOrdinals() {
        CalendarBean bean = new CalendarBean();
        int[] centuries = { 1, 2, 3, 4, 10, 11, 12, 13, 18, 21, 22, 23, 101, 111, 112, 121 };
        String[] expected = { "1st", "2nd", "3rd", "4th", "10th", "11th", "12th", "13th", "18th", "21st", "22nd", "23rd", "101st", "111th", "112th",
                "121st" };
        for (int i = 0; i < centuries.length; i++) {
            assertEquals(expected[i], bean.getCenturyLabel(centuries[i], Locale.ENGLISH));
        }
        assertEquals("21st", bean.getCenturyLabel(21, Locale.US));
    }

    /**
     * @see CalendarBean#getCenturyLabel(Integer,Locale)
     * @verifies format French ordinals
     */
    @Test
    void getCenturyLabel_shouldFormatFrenchOrdinals() {
        CalendarBean bean = new CalendarBean();
        assertEquals("1er", bean.getCenturyLabel(1, Locale.FRENCH));
        assertEquals("2e", bean.getCenturyLabel(2, Locale.FRENCH));
        assertEquals("21e", bean.getCenturyLabel(21, Locale.FRENCH));
    }

    /**
     * @see CalendarBean#getCenturyLabel(Integer,Locale)
     * @verifies format ordinals for other viewer languages
     */
    @Test
    void getCenturyLabel_shouldFormatOrdinalsForOtherViewerLanguages() {
        CalendarBean bean = new CalendarBean();
        String[][] expected = { { "de", "18." }, { "pl", "18." }, { "nb", "18." }, { "nn", "18." }, { "no", "18." }, { "es", "18.\u00BA" },
                { "pt", "18\u00BA" }, { "it", "18\u00BA" }, { "nl", "18e" }, { "ja", "\u7B2C18" }, { "ar", "18" }, { "he", "18" }, { "iw", "18" } };
        for (String[] e : expected) {
            assertEquals(e[1], bean.getCenturyLabel(18, Locale.forLanguageTag(e[0])), e[0]);
        }
    }

    /**
     * @see CalendarBean#getCenturyLabel(Integer,Locale)
     * @verifies format negative centuries with minus sign
     */
    @Test
    void getCenturyLabel_shouldFormatNegativeCenturiesWithMinusSign() {
        CalendarBean bean = new CalendarBean();
        assertEquals("\u22121st", bean.getCenturyLabel(-1, Locale.ENGLISH));
        assertEquals("\u22123rd", bean.getCenturyLabel(-3, Locale.ENGLISH));
        assertEquals("\u22121er", bean.getCenturyLabel(-1, Locale.FRENCH));
        assertEquals("\u22124.", bean.getCenturyLabel(-4, Locale.GERMAN));
    }

    /**
     * @see CalendarBean#getCenturyLabel(Integer,Locale)
     * @verifies append period for languages without own rule
     */
    @Test
    void getCenturyLabel_shouldAppendPeriodForLanguagesWithoutOwnRule() {
        CalendarBean bean = new CalendarBean();
        assertEquals("18.", bean.getCenturyLabel(18, Locale.forLanguageTag("xx")));
        assertEquals("18.", bean.getCenturyLabel(18, Locale.ROOT));
    }
}
