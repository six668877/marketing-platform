package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.service.StrategyArmory.Snapshot;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StrategyArmoryTest {
    private final StrategyArmory armory = new StrategyArmory();

    private static LotteryPrize prize(long id, int weight) {
        LotteryPrize prize = new LotteryPrize();
        prize.setId(id);
        prize.setWeight(weight);
        return prize;
    }

    private static List<LotteryPrize> pool(int lastWeight) {
        return Arrays.asList(prize(1, 5000), prize(2, 3000), prize(3, 1500), prize(4, 400), prize(5, lastWeight));
    }

    private Snapshot load(List<LotteryPrize> prizes) {
        return armory.assemble(1002L, prizes, armory.current(1002L));
    }

    @Test
    void buildsAllTiersAndReusesEquivalentConfiguration() {
        Snapshot snapshot = load(pool(100));
        assertThat(snapshot.tableFor(0).totalWeight()).isEqualTo(10000);
        assertThat(snapshot.tableFor(999)).isSameAs(snapshot.tableFor(0));
        assertThat(snapshot.tableFor(1000).totalWeight()).isEqualTo(5000);
        assertThat(snapshot.tableFor(2999)).isSameAs(snapshot.tableFor(1000));
        assertThat(snapshot.tableFor(3000).totalWeight()).isEqualTo(2000);
        assertThat(snapshot.tableFor(Long.MAX_VALUE)).isSameAs(snapshot.tableFor(3000));
        assertThat(load(pool(100))).isSameAs(snapshot);
    }

    @Test
    void stockTimestampAndUnlockChangesDoNotRebuildTables() {
        List<LotteryPrize> initial = pool(100);
        initial.get(4).setRemainingStock(1);
        Snapshot snapshot = load(initial);
        List<LotteryPrize> fresh = pool(100);
        LotteryPrize current = fresh.get(4);
        current.setRemainingStock(0);
        current.setUpdatedAt(LocalDateTime.of(2026, 1, 1, 12, 0));
        current.setUnlockCount(20);
        Snapshot reused = load(fresh);
        assertThat(reused).isSameAs(snapshot);
        LotteryPrize picked = WeightedPrizePicker.pick(fresh, reused.tableFor(3000), bound -> bound - 1);
        assertThat(picked).isSameAs(current);
        assertThat(picked.getRemainingStock()).isZero();
    }

    @Test
    void weightChangeReplacesAllTiersWithoutMutatingOldSnapshot() {
        List<LotteryPrize> prizes = pool(100);
        Snapshot old = load(prizes);
        prizes.get(4).setWeight(200);
        Snapshot updated = load(prizes);
        assertThat(updated).isNotSameAs(old);
        assertThat(updated.tableFor(0).totalWeight()).isEqualTo(10100);
        assertThat(updated.tableFor(1000).totalWeight()).isEqualTo(5100);
        assertThat(updated.tableFor(3000).totalWeight()).isEqualTo(2100);
        assertThat(old.tableFor(0).totalWeight()).isEqualTo(10000);
        assertThat(old.tableFor(1000).totalWeight()).isEqualTo(5000);
        assertThat(old.tableFor(3000).totalWeight()).isEqualTo(2000);
    }

    @Test
    void detectsMembershipAndOrderEvenWithEqualWeights() {
        List<LotteryPrize> prizes = new ArrayList<>(Arrays.asList(prize(2, 1), prize(3, 1)));
        Snapshot first = load(prizes);
        assertThat(first.tableFor(3000).prizeIndex(0)).isOne();
        Collections.swap(prizes, 0, 1);
        Snapshot reordered = load(prizes);
        assertThat(reordered).isNotSameAs(first);
        assertThat(reordered.tableFor(3000).prizeIndex(0)).isZero();
        prizes.get(0).setId(6L);
        Snapshot replaced = load(prizes);
        assertThat(replaced.tableFor(3000).isEmpty()).isTrue();
        assertThat(replaced.tableFor(1000).prizeIndex(0)).isOne();
        prizes.add(prize(5, 2));
        assertThat(load(prizes).tableFor(3000).totalWeight()).isEqualTo(2);
        prizes.remove(2);
        assertThat(load(prizes).tableFor(3000).isEmpty()).isTrue();
    }

    @Test
    void otherStrategiesHaveTheirOwnFullPool() {
        Snapshot original = load(pool(100));
        Snapshot other = armory.assemble(2001L, pool(100), null);
        assertThat(other.tableFor(3000)).isSameAs(other.tableFor(0));
        assertThat(other.tableFor(3000).totalWeight()).isEqualTo(10000);
        assertThat(armory.current(1002L)).isSameAs(original);
    }

    @Test
    void failedRefreshDoesNotReplaceWorkingTables() {
        Snapshot previous = load(pool(100));
        assertThatThrownBy(() -> load(pool(0))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> load(Collections.emptyList())).isInstanceOf(IllegalArgumentException.class);
        assertThat(armory.current(1002L)).isSameAs(previous);
        assertThat(load(pool(100))).isSameAs(previous);
    }

    @Test
    void lateQueryCannotOverwriteNewlyPublishedConfiguration() {
        Snapshot beforeSlowQuery = load(pool(100));
        Snapshot newer = load(pool(300));
        Snapshot local = armory.assemble(1002L, pool(200), beforeSlowQuery);
        assertThat(local.tableFor(3000).totalWeight()).isEqualTo(2100);
        assertThat(armory.current(1002L)).isSameAs(newer);
        assertThat(newer.tableFor(3000).totalWeight()).isEqualTo(2200);
    }

    @Test
    void hundredColdRequestsShareOneSnapshot() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(100);
        CountDownLatch ready = new CountDownLatch(100);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Snapshot>> results = new ArrayList<>();
        try {
            for (int i = 0; i < 100; i++) {
                results.add(pool.submit(() -> {
                    Snapshot before = armory.current(1002L);
                    ready.countDown();
                    start.await();
                    return armory.assemble(1002L, pool(100), before);
                }));
            }
            assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            Snapshot shared = results.get(0).get(10, TimeUnit.SECONDS);
            assertThat(shared).isNotNull().isSameAs(armory.current(1002L));
            for (Future<Snapshot> result : results) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isSameAs(shared);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void concurrentRefreshesKeepEachReaderOnOneCompleteVersion() throws Exception {
        List<LotteryPrize> a = pool(100);
        List<LotteryPrize> b = pool(200);
        Collections.reverse(b);
        load(a);
        ExecutorService workers = Executors.newFixedThreadPool(8);
        CountDownLatch ready = new CountDownLatch(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                int worker = i;
                results.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int round = 0; round < 500; round++) {
                        boolean useA = (round + worker) % 2 == 0;
                        Snapshot local = load(useA ? a : b);
                        assertVersion(local, useA);
                        Snapshot published = armory.current(1002L);
                        assertVersion(published, published.tableFor(0).totalWeight() == 10000);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> result : results) {
                result.get(20, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static void assertVersion(Snapshot snapshot, boolean useA) {
        assertThat(snapshot.tableFor(0).totalWeight()).isEqualTo(useA ? 10000 : 10100);
        assertThat(snapshot.tableFor(1000).totalWeight()).isEqualTo(useA ? 5000 : 5100);
        assertThat(snapshot.tableFor(3000).totalWeight()).isEqualTo(useA ? 2000 : 2100);
        assertThat(snapshot.tableFor(1000).prizeIndex(0)).isEqualTo(useA ? 1 : 0);
        assertThat(snapshot.tableFor(3000).prizeIndex(0)).isEqualTo(useA ? 2 : 0);
    }
}
