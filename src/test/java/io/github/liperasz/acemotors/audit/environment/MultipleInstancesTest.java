package io.github.liperasz.acemotors.audit.environment;

import io.github.liperasz.acemotors.service.AccountService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

// Várias instâncias da API no mesmo banco: o @Scheduled e a execução na subida rodam em cada instância,
// sem lock entre elas. Aqui duas "instâncias" anonimizam as mesmas contas vencidas ao mesmo tempo
class MultipleInstancesTest extends EnvironmentTestSupport {

    private static final int ACCOUNTS = 3;

    @Autowired
    private AccountService accountService;

    @RepeatedTest(3)
    @DisplayName("Tarefa de anonimização em duas instâncias ao mesmo tempo → cada conta anonimizada uma vez, sem erro")
    void shouldAnonymizeOnceWithoutErrors_whenTwoInstancesRunTheJobTogether() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < ACCOUNTS; i++) {
            ids.add(expiredAccount());
        }

        // As duas instâncias acham as mesmas contas vencidas e anonimizam cada uma (como o job faz)
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> instances = new ArrayList<>();
            for (int instance = 0; instance < 2; instance++) {
                instances.add(pool.submit(() -> {
                    start.await();
                    for (Long id : ids) {
                        try {
                            accountService.anonymize(id);
                        } catch (RuntimeException ex) {
                            errors.add(ex);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> instance : instances) {
                instance.get();
            }
        } finally {
            pool.shutdownNow();
        }

        for (Long id : ids) {
            assertThat(jdbc.queryForObject("SELECT email FROM person WHERE id = ?", String.class, id))
                    .as("conta %d anonimizada", id).isEqualTo("removed-" + id + "@anonymized.invalid");
            assertThat(count("SELECT COUNT(*) FROM client WHERE id = ? AND anonymized_at IS NOT NULL", id))
                    .isEqualTo(1);
        }
        assertThat(errors)
                .as("%s: erros nas instâncias concorrentes (cada um vira log de erro e transação desfeita)", engine())
                .extracting(error -> error.getClass().getSimpleName() + ": " + error.getMessage())
                .isEmpty();
    }

    // Cliente que desativou a conta há mais tempo que o prazo de 30 dias
    private long expiredAccount() {
        Buyer buyer = newBuyer("instancias");
        expectStatus(call(HttpMethod.DELETE, "/me", buyer.token(), null), 204, "desativação");
        jdbc.update("UPDATE client SET deactivated_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(31, ChronoUnit.DAYS)), buyer.id());
        return buyer.id();
    }
}
