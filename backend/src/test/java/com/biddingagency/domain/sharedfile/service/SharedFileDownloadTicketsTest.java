package com.biddingagency.domain.sharedfile.service;

import com.biddingagency.domain.sharedfile.SharedFileError;
import com.biddingagency.domain.sharedfile.SharedFileException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class SharedFileDownloadTicketsTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final Instant T0 = Instant.parse("2026-11-18T01:00:00Z");

    private Instant now = T0;
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private final SharedFileDownloadTickets tickets = new SharedFileDownloadTickets(clock, 60);

    private static SharedFileService.Download download() {
        return new SharedFileService.Download(UUID.randomUUID(), "a.zip", 3, "shared-files/1_data.bin", null);
    }

    private SharedFileError failure(String ticket) {
        return catchThrowableOfType(() -> tickets.redeem(ticket), SharedFileException.class).getError();
    }

    @Test
    @DisplayName("TC-SHARE-047")
    void 받기표_한번만_정해진시간() {
        SharedFileService.Download first = download();
        String once = tickets.issue(first);

        assertThat(tickets.redeem(once)).isSameAs(first);
        assertThat(failure(once)).isEqualTo(SharedFileError.TICKET_INVALID);

        String late = tickets.issue(download());
        now = T0.plus(Duration.ofSeconds(61));
        assertThat(failure(late)).isEqualTo(SharedFileError.TICKET_INVALID);

        assertThat(failure("no-such-ticket")).isEqualTo(SharedFileError.TICKET_INVALID);
        assertThat(failure(null)).isEqualTo(SharedFileError.TICKET_INVALID);
    }

    @Test
    @DisplayName("TC-SHARE-047 표는 매번 다르고 주소에 그대로 실린다")
    void 받기표_매번다름_주소안전() {
        String a = tickets.issue(download());
        String b = tickets.issue(download());

        assertThat(a).isNotEqualTo(b).matches("[A-Za-z0-9_-]{43}");
    }
}
