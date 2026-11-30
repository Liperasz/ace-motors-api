package io.github.liperasz.acemotors.job;

import io.github.liperasz.acemotors.service.AccountService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Tarefa agendada que anonimiza as contas desativadas há mais tempo que o prazo.
// Roda todo dia (app.account.anonymization-cron, padrão 3h da manhã) e uma vez quando a API sobe,
// para não depender de a API estar no ar exatamente no horário
@Component
public class AccountAnonymizationJob {

    private static final Logger log = LoggerFactory.getLogger(AccountAnonymizationJob.class);

    private final AccountService accountService;

    public AccountAnonymizationJob (AccountService accountService) {
        this.accountService = accountService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        run();
    }

    @Scheduled(cron = "${app.account.anonymization-cron}")
    public void run() {
        for (Long clientId : accountService.findExpiredIds()) {
            try {
                accountService.anonymize(clientId);
            } catch (RuntimeException ex) {
                // Uma conta com problema não impede as outras; tenta de novo na próxima execução
                log.error("Falha ao anonimizar o cliente {}", clientId, ex);
            }
        }
    }
}
