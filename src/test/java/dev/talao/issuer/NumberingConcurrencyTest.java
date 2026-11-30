package dev.talao.issuer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.talao.PostgresTestBase;
import dev.talao.TestData;
import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class NumberingConcurrencyTest extends PostgresTestBase {

    @Autowired
    IssuerRepository issuers;

    @Autowired
    SeriesCounter counter;

    @Autowired
    TransactionTemplate tx;

    private Issuer newIssuer() {
        return issuers.insert(TaxId.parse(TestData.cnpj()).orElseThrow(), "Numeração Teste Ltda", "110042490114",
                Uf.SP, TaxRegime.LUCRO_REAL);
    }

    private long nextInOwnTransaction(Issuer issuer, int series) {
        Long number = tx.execute(status -> counter.next(issuer.id(), series));
        return number;
    }

    @Test
    void concurrentCallersGetConsecutiveNumbersWithoutGapsOrDuplicates() throws Exception {
        Issuer issuer = newIssuer();
        int callers = 30;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(callers)) {
            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return nextInOwnTransaction(issuer, 1);
                }));
            }
            start.countDown();
            List<Long> numbers = new ArrayList<>();
            for (Future<Long> result : results) {
                numbers.add(result.get());
            }
            assertThat(numbers).containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, callers).boxed().toList());
        }
    }

    @Test
    void eachSeriesCountsOnItsOwn() {
        Issuer issuer = newIssuer();

        nextInOwnTransaction(issuer, 1);
        nextInOwnTransaction(issuer, 1);

        assertThat(nextInOwnTransaction(issuer, 2)).isEqualTo(1L);
        assertThat(nextInOwnTransaction(issuer, 1)).isEqualTo(3L);
    }

    @Test
    void aRolledBackTransactionReleasesItsNumber() {
        Issuer issuer = newIssuer();

        tx.executeWithoutResult(status -> {
            counter.next(issuer.id(), 1);
            status.setRollbackOnly();
        });

        assertThat(nextInOwnTransaction(issuer, 1)).isEqualTo(1L);
    }

    @Test
    void refusesToRunOutsideATransaction() {
        Issuer issuer = newIssuer();

        assertThatThrownBy(() -> counter.next(issuer.id(), 1)).isInstanceOf(IllegalTransactionStateException.class);
    }
}
