package com.eva.workflow.approval.application.admin;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.eva.workflow.approval.api.dto.admin.HolidayImportResultResponse;
import com.eva.workflow.approval.application.exception.ApplicationConfigurationException;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.HolidayRepository;

@ExtendWith(MockitoExtension.class)
class HolidayAutoImportJobTest {

    @Mock
    private AdminHolidayService adminHolidayService;

    @Mock
    private HolidayRepository holidayRepository;

    @Test
    void importsThisYearAndNextYear() {
        when(adminHolidayService.importYear(anyInt())).thenReturn(new HolidayImportResultResponse(10, 0));

        jobAt("2026-06-15T04:00:00Z").importMissingYears();

        verify(adminHolidayService).importYear(2026);
        verify(adminHolidayService).importYear(2027);
    }

    @Test
    void takesTheYearFromTaipeiTime() {
        when(adminHolidayService.importYear(anyInt())).thenReturn(new HolidayImportResultResponse(10, 0));

        // Already 2027-01-01 00:30 in Taipei.
        jobAt("2026-12-31T16:30:00Z").importMissingYears();

        verify(adminHolidayService, never()).importYear(2026);
        verify(adminHolidayService).importYear(2027);
        verify(adminHolidayService).importYear(2028);
    }

    /** Importing again would bring back a holiday that an admin has deleted. */
    @Test
    void leavesAnImportedYearAlone() {
        when(holidayRepository.existsByDate(LocalDate.of(2026, 1, 1))).thenReturn(true);
        when(holidayRepository.existsByDate(LocalDate.of(2027, 1, 1))).thenReturn(false);
        when(adminHolidayService.importYear(2027)).thenReturn(new HolidayImportResultResponse(10, 0));

        jobAt("2026-06-15T04:00:00Z").importMissingYears();

        verify(adminHolidayService, never()).importYear(2026);
        verify(adminHolidayService).importYear(2027);
    }

    @Test
    void aFailedYearDoesNotStopTheOther() {
        when(adminHolidayService.importYear(2026))
                .thenThrow(new ApplicationConfigurationException("CALENDAR_API_UNAVAILABLE"));
        when(adminHolidayService.importYear(2027))
                .thenThrow(new ApplicationConfigurationException("CALENDAR_API_UNAVAILABLE"));

        assertThatCode(() -> jobAt("2026-06-15T04:00:00Z").importMissingYears()).doesNotThrowAnyException();

        verify(adminHolidayService).importYear(2027);
    }

    private HolidayAutoImportJob jobAt(String instant) {
        return new HolidayAutoImportJob(
                adminHolidayService, holidayRepository, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }
}
