package com.onetoall.messaging;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxRelayTest {

    @Test
    void backoffGrowsExponentially() {
        assertThat(OutboxRelay.backoffSeconds(1, 60)).isEqualTo(2);
        assertThat(OutboxRelay.backoffSeconds(2, 60)).isEqualTo(4);
        assertThat(OutboxRelay.backoffSeconds(3, 60)).isEqualTo(8);
    }

    @Test
    void backoffIsCapped() {
        assertThat(OutboxRelay.backoffSeconds(10, 60)).isEqualTo(60);
        assertThat(OutboxRelay.backoffSeconds(100, 60)).isEqualTo(60);
    }
}
