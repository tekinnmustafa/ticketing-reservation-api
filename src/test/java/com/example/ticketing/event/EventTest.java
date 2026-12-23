package com.example.ticketing.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final Instant STARTS_AT = Instant.parse("2030-06-01T18:00:00Z");
    private static final Instant BEFORE_START = STARTS_AT.minusSeconds(1);

    private final Event event =
            new Event(OWNER, "Concert", "Main Hall", STARTS_AT, STARTS_AT.plus(Duration.ofHours(2)), 100);

    @Test
    void isCreatedAsDraft() {
        assertThat(event.isPublished()).isFalse();
    }

    @Test
    void canBePublishedBeforeItStarts() {
        event.publish(BEFORE_START);

        assertThat(event.isPublished()).isTrue();
    }

    @Test
    void cannotBePublishedTwice() {
        event.publish(BEFORE_START);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.publish(BEFORE_START))
                .returns(ErrorCode.EVENT_ALREADY_PUBLISHED, ConflictException::getCode);
    }

    @Test
    void cannotBePublishedFromTheMomentItStarts() {
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.publish(STARTS_AT))
                .returns(ErrorCode.EVENT_ALREADY_STARTED, ConflictException::getCode);
        assertThat(event.isPublished()).isFalse();
    }

    @Test
    void cannotBeChangedFromTheMomentItStarts() {
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.update("New", "New", STARTS_AT, STARTS_AT.plusSeconds(1), 1, STARTS_AT))
                .returns(ErrorCode.EVENT_ALREADY_STARTED, ConflictException::getCode);
        assertThat(event.getTitle()).isEqualTo("Concert");
    }

    @Test
    void rejectsAnOutdatedVersion() {
        event.requireVersion(0);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> event.requireVersion(1))
                .returns(ErrorCode.VERSION_CONFLICT, ConflictException::getCode);
    }

    @Test
    void knowsItsOwner() {
        assertThat(event.isOwnedBy(OWNER)).isTrue();
        assertThat(event.isOwnedBy(UUID.randomUUID())).isFalse();
    }
}
