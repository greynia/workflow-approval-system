package com.eva.workflow.approval.application.request;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.eva.workflow.approval.application.exception.BadRequestApplicationException;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.CompanyWorkScheduleEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.EmployeeScheduleEntity;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class LeaveQuotaEngine {

    private static final int MINIMUM_UNIT_MINUTES = 30;

    // Only matters if no working days are left on the calendar; the search must end somewhere.
    private static final int WORKING_DAY_SEARCH_LIMIT = 90;

    private final CompanyWorkScheduleService companyWorkScheduleService;
    private final HolidayCalendarService holidayCalendarService;
    private final EmployeeScheduleService employeeScheduleService;

    @Transactional(readOnly = true)
    public int calculateDurationMinutes(Long employeeId, LocalDateTime startTime, LocalDateTime endTime) {
        return totalMinutes(calculateMinutesByYear(employeeId, startTime, endTime));
    }

    /** Working minutes of a leave request, split by the calendar year each day falls in. */
    @Transactional(readOnly = true)
    public Map<Integer, Integer> calculateMinutesByYear(Long employeeId, LocalDateTime startTime, LocalDateTime endTime) {
        validateRequestWindow(startTime, endTime);

        Map<Integer, Integer> minutesByYear = workingMinutesByYear(employeeId, startTime, endTime);

        int totalMinutes = totalMinutes(minutesByYear);
        if (totalMinutes < MINIMUM_UNIT_MINUTES || totalMinutes % MINIMUM_UNIT_MINUTES != 0) {
            throw new BadRequestApplicationException("INVALID_DURATION_UNIT");
        }

        return minutesByYear;
    }

    /** The first date with at least {@code workingDays} working days before it, counting from {@code from} on. */
    @Transactional(readOnly = true)
    public LocalDate dateAfterWorkingDays(LocalDate from, int workingDays) {
        String workDays = companyWorkScheduleService.getEffectiveSchedule(from).getWorkDays();
        LocalDate limit = from.plusDays(WORKING_DAY_SEARCH_LIMIT);
        Set<LocalDate> holidays = holidayCalendarService.getHolidayDatesBetween(from, limit);

        LocalDate date = from;
        for (int remaining = workingDays; remaining > 0 && date.isBefore(limit); date = date.plusDays(1)) {
            if (!holidays.contains(date) && !isNonWorkingDay(date.getDayOfWeek(), workDays)) {
                remaining--;
            }
        }
        return date;
    }

    /**
     * Working minutes between two times, split by calendar year and without any of the limits on new
     * requests; empty if there are none.
     */
    @Transactional(readOnly = true)
    public Map<Integer, Integer> workingMinutesByYear(Long employeeId, LocalDateTime startTime, LocalDateTime endTime) {
        if (!endTime.isAfter(startTime)) {
            return Map.of();
        }
        CompanyWorkScheduleEntity companySchedule = companyWorkScheduleService.getEffectiveSchedule(startTime.toLocalDate());

        EmployeeScheduleEntity employeeSchedule = employeeScheduleService.getActiveSchedule(employeeId, startTime.toLocalDate());
        if (employeeSchedule != null && !"STANDARD".equals(employeeSchedule.getScheduleType())) {
            throw new BadRequestApplicationException("UNSUPPORTED_EMPLOYEE_SCHEDULE");
        }

        Set<LocalDate> holidays = holidayCalendarService.getHolidayDatesBetween(startTime.toLocalDate(), endTime.toLocalDate());

        Map<Integer, Integer> minutesByYear = new TreeMap<>();
        for (LocalDate currentDate = startTime.toLocalDate();
             !currentDate.isAfter(endTime.toLocalDate());
             currentDate = currentDate.plusDays(1)) {
            if (holidays.contains(currentDate) || isNonWorkingDay(currentDate.getDayOfWeek(), companySchedule.getWorkDays())) {
                continue;
            }

            LocalDateTime workStart = currentDate.atTime(companySchedule.getWorkStart());
            LocalDateTime workEnd = currentDate.atTime(companySchedule.getWorkEnd());
            LocalDateTime effectiveStart = max(startTime, workStart);
            LocalDateTime effectiveEnd = min(endTime, workEnd);

            if (!effectiveEnd.isAfter(effectiveStart)) {
                continue;
            }

            int workingMinutes = (int) ChronoUnit.MINUTES.between(effectiveStart, effectiveEnd) - overlapMinutes(
                    effectiveStart,
                    effectiveEnd,
                    currentDate.atTime(companySchedule.getLunchStart()),
                    currentDate.atTime(companySchedule.getLunchEnd())
            );
            if (workingMinutes > 0) {
                minutesByYear.merge(currentDate.getYear(), workingMinutes, Integer::sum);
            }
        }

        return minutesByYear;
    }

    private int totalMinutes(Map<Integer, Integer> minutesByYear) {
        return minutesByYear.values().stream().mapToInt(Integer::intValue).sum();
    }

    private void validateRequestWindow(LocalDateTime startTime, LocalDateTime endTime) {
        if (!endTime.isAfter(startTime)) {
            throw new BadRequestApplicationException("endTime must be after startTime");
        }
        if (ChronoUnit.DAYS.between(startTime.toLocalDate(), endTime.toLocalDate()) >= LeavePolicy.MAX_CALENDAR_DAYS) {
            throw new BadRequestApplicationException("LEAVE_TOO_LONG");
        }
        if (!isHalfHourAligned(startTime.toLocalTime()) || !isHalfHourAligned(endTime.toLocalTime())) {
            throw new BadRequestApplicationException("INVALID_DURATION_UNIT");
        }
    }

    private boolean isHalfHourAligned(LocalTime time) {
        return time.getSecond() == 0 && time.getNano() == 0 && (time.getMinute() == 0 || time.getMinute() == 30);
    }

    private boolean isNonWorkingDay(DayOfWeek dayOfWeek, String workDaysJson) {
        int isoDay = dayOfWeek.getValue();
        return !workDaysJson.contains(String.valueOf(isoDay));
    }

    private int overlapMinutes(
            LocalDateTime rangeStart,
            LocalDateTime rangeEnd,
            LocalDateTime lunchStart,
            LocalDateTime lunchEnd
    ) {
        LocalDateTime start = max(rangeStart, lunchStart);
        LocalDateTime end = min(rangeEnd, lunchEnd);
        if (!end.isAfter(start)) {
            return 0;
        }
        return (int) ChronoUnit.MINUTES.between(start, end);
    }

    private LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
