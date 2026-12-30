package com.lxy.marketing.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProbabilityTableTest {
    @Test
    void usesOriginalIndexesAndExactIntegerWeights() {
        int[] weights = {9, 1, 8, 3, 7};
        ProbabilityTable table = new ProbabilityTable(weights, i -> i == 1 || i >= 3);
        weights[1] = 100;
        assertThat(table.totalWeight()).isEqualTo(11L);
        int[] hits = new int[weights.length];
        for (long ticket = 0; ticket < table.totalWeight(); ticket++) {
            hits[table.prizeIndex(ticket)]++;
        }
        assertThat(hits).containsExactly(0, 1, 0, 3, 7);
        assertThat(table.prizeIndex(1)).isEqualTo(3);
        assertThat(table.prizeIndex(4)).isEqualTo(4);
    }

    @Test
    void supportsMultiplePrefixesAboveIntegerRange() {
        int max = Integer.MAX_VALUE;
        ProbabilityTable table = new ProbabilityTable(new int[]{max, max, 1, max}, i -> true);
        assertThat(table.totalWeight()).isEqualTo(3L * max + 1);
        assertThat(table.prizeIndex(max - 1L)).isZero();
        assertThat(table.prizeIndex(max)).isOne();
        assertThat(table.prizeIndex(2L * max - 1)).isOne();
        assertThat(table.prizeIndex(2L * max)).isEqualTo(2);
        assertThat(table.prizeIndex(2L * max + 1)).isEqualTo(3);
        assertThat(table.prizeIndex(table.totalWeight() - 1)).isEqualTo(3);
    }

    @Test
    void emptyTierCannotBeDrawn() {
        ProbabilityTable table = new ProbabilityTable(new int[]{1, 2}, i -> false);
        assertThat(table.isEmpty()).isTrue();
        assertThat(table.totalWeight()).isZero();
        assertThatThrownBy(() -> table.prizeIndex(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void singlePrizeUsesHalfOpenInterval() {
        ProbabilityTable table = new ProbabilityTable(new int[]{5, 2}, i -> i == 1);
        assertThat(table.prizeIndex(0)).isOne();
        assertThat(table.prizeIndex(1)).isOne();
        assertThatThrownBy(() -> table.prizeIndex(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> table.prizeIndex(2)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsNonPositiveWeights(int weight) {
        assertThatThrownBy(() -> new ProbabilityTable(new int[]{1, weight}, i -> true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
