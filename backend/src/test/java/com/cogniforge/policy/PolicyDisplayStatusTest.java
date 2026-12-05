package com.cogniforge.policy;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PolicyDisplayStatusTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Test
    void approvedAndPastExpiryIsExpired() {
        assertThat(PolicyService.displayStatus("APPROVED", TODAY.minusDays(1), TODAY)).isEqualTo("EXPIRED");
    }

    @Test
    void publishedExpiringWithin30DaysIsExpiring() {
        assertThat(PolicyService.displayStatus("PUBLISHED", TODAY.plusDays(30), TODAY)).isEqualTo("EXPIRING");
    }

    @Test
    void approvedMoreThan30DaysAwayKeepsItsStatus() {
        assertThat(PolicyService.displayStatus("APPROVED", TODAY.plusDays(31), TODAY)).isEqualTo("APPROVED");
    }

    @Test
    void draftIsNeverExpiredOrExpiring() {
        assertThat(PolicyService.displayStatus("DRAFT", TODAY.minusDays(100), TODAY)).isEqualTo("DRAFT");
    }

    @Test
    void missingExpiryKeepsStatus() {
        assertThat(PolicyService.displayStatus("PUBLISHED", null, TODAY)).isEqualTo("PUBLISHED");
    }
}
