package com.fintrack.profile.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.profile.AnomalySensitivity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.DayOfWeek;

@RestController
@RequestMapping("/api/v1/profile")
class ProfileController {

    private final ProfileService service;

    ProfileController(ProfileService service) {
        this.service = service;
    }

    record ProfileRequest(String displayName, String currency, String timeZone, DayOfWeek weekStart, String locale,
                          AnomalySensitivity anomalySensitivity) {
    }

    record ProfileResponse(boolean onboarded, String displayName, String currency, String timeZone,
                           DayOfWeek weekStart, String locale, AnomalySensitivity anomalySensitivity) {

        static final ProfileResponse NOT_ONBOARDED = new ProfileResponse(false, null, null, null, null, null, null);

        static ProfileResponse of(Profile p) {
            return new ProfileResponse(true, p.displayName(), p.currency(), p.timeZone(), p.weekStart(), p.locale(),
                    p.anomalySensitivity());
        }
    }

    @GetMapping
    ProfileResponse get() {
        return service.find(CurrentUser.require()).map(ProfileResponse::of).orElse(ProfileResponse.NOT_ONBOARDED);
    }

    @PutMapping
    ProfileResponse update(@RequestBody ProfileRequest request) {
        return ProfileResponse.of(service.update(CurrentUser.require(), ProfileValues.parse(request)));
    }

    @PostMapping("/onboarding")
    ProfileResponse onboard(@RequestBody ProfileRequest request) {
        return ProfileResponse.of(service.onboard(CurrentUser.require(), ProfileValues.parse(request)));
    }
}
