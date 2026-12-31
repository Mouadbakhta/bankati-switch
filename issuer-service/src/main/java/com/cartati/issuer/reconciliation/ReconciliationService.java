package com.cartati.issuer.reconciliation;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.cartati.issuer.config.IssuerProperties;

/**
 * Réconciliation d'un fichier de compensation, à l'annonce Kafka ou à la demande : idempotente par fichier,
 * téléchargement chez le switch, contrôle du contenu, puis job Spring Batch synchrone. Sans {@code @Transactional} :
 * aucune transaction ouverte pendant les appels au switch ; le job gère les siennes.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final ReconciliationRegistry registry;
    private final SwitchClearingClient switchClient;
    private final JobLauncher jobLauncher;
    private final Job reconciliationJob;
    private final String issuerId;

    public ReconciliationService(ReconciliationRegistry registry, SwitchClearingClient switchClient,
                                 JobLauncher jobLauncher, Job reconciliationJob, IssuerProperties properties) {
        this.registry = registry;
        this.switchClient = switchClient;
        this.jobLauncher = jobLauncher;
        this.reconciliationJob = reconciliationJob;
        this.issuerId = properties.issuerId();
    }

    /** Réconciliation, et vrai si elle existait déjà (rejouée). */
    public record Result(Reconciliation reconciliation, boolean replayed) {
    }

    /** Demande de la console : l'annonce est relue chez le switch. */
    public Result reconcile(UUID fileId) {
        Optional<Result> known = known(fileId);
        if (known.isPresent()) {
            return known.get();
        }
        return reconcile(switchClient.describe(fileId));
    }

    /** Fichier annoncé (événement clearing.file.ready, ou description lue chez le switch). */
    public Result reconcile(AnnouncedFile announced) {
        Optional<Result> known = known(announced.fileId());
        if (known.isPresent()) {
            return known.get();
        }
        if (!issuerId.equals(announced.issuerId())) {
            throw new ForeignClearingFileException(announced.issuerId());
        }
        String content = switchClient.download(announced.fileId());
        Optional<String> invalid = ClearingFileFormat.check(announced, content);
        if (invalid.isPresent()) {
            log.warn("Fichier de compensation {} refusé : {}", announced.fileId(), invalid.get());
            return insertOrReplay(announced.fileId(), () -> registry.invalid(announced, content, invalid.get()));
        }
        Result opened = insertOrReplay(announced.fileId(), () -> registry.start(announced, content));
        return opened.replayed() ? opened : new Result(run(opened.reconciliation()), false);
    }

    private Optional<Result> known(UUID fileId) {
        return registry.findByFileId(fileId).map(existing -> {
            if (existing.isRunning()) {
                throw new ReconciliationInProgressException(fileId);
            }
            return new Result(existing, true);
        });
    }

    /** Le même fichier reçu en même temps par une autre voie : la contrainte unique tranche. */
    private Result insertOrReplay(UUID fileId, Supplier<Reconciliation> insert) {
        try {
            return new Result(insert.get(), false);
        } catch (DataIntegrityViolationException duplicate) {
            return known(fileId).orElseThrow(() -> duplicate);
        }
    }

    private Reconciliation run(Reconciliation opened) {
        String failure;
        try {
            JobExecution execution = jobLauncher.run(reconciliationJob, new JobParametersBuilder()
                    .addString(ReconciliationJobConfig.RECONCILIATION_ID, opened.getId().toString())
                    .toJobParameters());
            if (execution.getStatus() == BatchStatus.COMPLETED) {
                return registry.get(opened.getId());
            }
            failure = execution.getAllFailureExceptions().stream().findFirst()
                    .map(Throwable::getMessage).orElse(execution.getExitStatus().getExitCode());
        } catch (Exception e) {
            failure = e.getMessage();
        }
        log.error("Réconciliation du fichier {} en échec : {}", opened.getFileId(), failure);
        registry.discard(opened.getId());
        throw new ReconciliationFailedException(failure);
    }
}
