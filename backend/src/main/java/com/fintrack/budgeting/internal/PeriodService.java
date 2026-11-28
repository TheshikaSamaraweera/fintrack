package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.PeriodStatus;
import com.fintrack.budgeting.PeriodView;
import com.fintrack.budgeting.WriteContext;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

@Service
class PeriodService implements PeriodApi {

    private final PeriodStore periods;
    private final PeriodProcessor processor;
    private final UserWriteLock locks;
    private final ProfileApi profiles;
    private final Clock clock;

    PeriodService(PeriodStore periods, PeriodProcessor processor, UserWriteLock locks, ProfileApi profiles, Clock clock) {
        this.periods = periods;
        this.processor = processor;
        this.locks = locks;
        this.profiles = profiles;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public WriteContext beginWrite(UUID userId, LocalDate businessDate) {
        ZoneId zone = profiles.requireTimeZone(userId);
        locks.lock(userId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        processor.catchUp(userId, zone, today);
        PeriodView period = periods.find(userId, YearMonth.from(businessDate))
                .filter(p -> p.status() == PeriodStatus.OPEN)
                .orElseThrow(() -> ApiException.conflict(ErrorCode.PERIOD_CLOSED,
                        YearMonth.from(businessDate) + " is closed; transactions can't be added or changed there"));
        return new WriteContext(period.id(), today, zone);
    }

    @Override
    @Transactional(readOnly = true)
    public PeriodView currentMonth(UUID userId) {
        YearMonth ym = YearMonth.from(profiles.today(userId));
        return periods.find(userId, ym).orElse(new PeriodView(null, ym, PeriodStatus.OPEN));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PeriodView> find(UUID userId, YearMonth yearMonth) {
        return periods.find(userId, yearMonth);
    }

    @Transactional
    PeriodView closeEarly(UUID userId, YearMonth ym) {
        ZoneId zone = profiles.requireTimeZone(userId);
        locks.lock(userId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        processor.catchUp(userId, zone, today);
        PeriodView period = periods.find(userId, ym)
                .orElseThrow(() -> ApiException.notFound("No period for " + ym));
        if (period.status() == PeriodStatus.OPEN) {
            processor.closeEarly(userId, zone, today, period);
        }
        return periods.find(userId, ym).orElseThrow();
    }
}
