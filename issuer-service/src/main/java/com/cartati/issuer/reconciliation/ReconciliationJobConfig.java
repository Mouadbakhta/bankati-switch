package com.cartati.issuer.reconciliation;

import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.mapping.PassThroughLineMapper;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Job Spring Batch de la réconciliation, lancé une fois par fichier (paramètre : reconciliationId) :
 * <ol>
 *   <li>{@code reconciliationLoadStep} (chunk) : lit le CSV reçu ligne à ligne, garde les lignes D et les écrit
 *       par paquets dans {@code reconciliation_lines} ;</li>
 *   <li>{@code reconciliationCompareStep} (tasklet) : rapprochement SQL avec les opérations de l'émetteur, écarts et
 *       totaux écrits, réconciliation COMPLETED, dans une seule transaction ({@link ReconciliationComparator}).</li>
 * </ol>
 */
@Configuration
public class ReconciliationJobConfig {

    public static final String JOB_NAME = "reconciliationJob";
    static final String RECONCILIATION_ID = "reconciliationId";

    @Bean
    public Job reconciliationJob(JobRepository jobs, Step reconciliationLoadStep, Step reconciliationCompareStep) {
        return new JobBuilder(JOB_NAME, jobs).start(reconciliationLoadStep).next(reconciliationCompareStep).build();
    }

    @Bean
    public Step reconciliationLoadStep(JobRepository jobs, PlatformTransactionManager transactionManager,
                                       FlatFileItemReader<String> clearingFileReader,
                                       JdbcBatchItemWriter<ClearingFileLine> reconciliationLineWriter,
                                       ReconciliationProperties properties) {
        // H et T filtrés (null) ; le fichier a déjà été contrôlé en entier avant le job (ClearingFileFormat.check)
        ItemProcessor<String, ClearingFileLine> parse = row -> ClearingFileFormat.parseLine(row).orElse(null);
        return new StepBuilder("reconciliationLoadStep", jobs)
                .<String, ClearingFileLine>chunk(properties.chunkSize(), transactionManager)
                .reader(clearingFileReader)
                .processor(parse)
                .writer(reconciliationLineWriter)
                .build();
    }

    @Bean
    public Step reconciliationCompareStep(JobRepository jobs, PlatformTransactionManager transactionManager,
                                          ReconciliationComparator comparator) {
        return new StepBuilder("reconciliationCompareStep", jobs)
                .tasklet((contribution, context) -> {
                    comparator.compare(UUID.fromString((String) context.getStepContext().getJobParameters()
                            .get(RECONCILIATION_ID)));
                    return RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    public FlatFileItemReader<String> clearingFileReader(
            ReconciliationRepository reconciliations,
            @Value("#{jobParameters['" + RECONCILIATION_ID + "']}") String reconciliationId) {
        String content = reconciliations.findById(UUID.fromString(reconciliationId)).orElseThrow().getContent();
        return new FlatFileItemReaderBuilder<String>()
                .name("clearingFileReader")
                .resource(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)))
                .encoding(StandardCharsets.UTF_8.name())
                .lineMapper(new PassThroughLineMapper())
                .saveState(false)
                .build();
    }

    @Bean
    @StepScope
    public JdbcBatchItemWriter<ClearingFileLine> reconciliationLineWriter(
            DataSource dataSource,
            @Value("#{jobParameters['" + RECONCILIATION_ID + "']}") String reconciliationId) {
        UUID id = UUID.fromString(reconciliationId);
        return new JdbcBatchItemWriterBuilder<ClearingFileLine>()
                .dataSource(dataSource)
                .sql("INSERT INTO reconciliation_lines (reconciliation_id, line_type, operation_id, transaction_id, "
                        + "refund_id, merchant_id, masked_pan, amount, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .itemPreparedStatementSetter((line, ps) -> {
                    ps.setObject(1, id);
                    ps.setString(2, line.lineType().name());
                    ps.setObject(3, line.operationId());
                    ps.setObject(4, line.transactionId());
                    ps.setObject(5, line.refundId());
                    ps.setString(6, line.merchantId());
                    ps.setString(7, line.maskedPan());
                    ps.setLong(8, line.amount());
                    ps.setObject(9, line.occurredAt().atOffset(ZoneOffset.UTC));
                })
                .build();
    }
}
