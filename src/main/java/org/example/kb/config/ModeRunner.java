package org.example.kb.config;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

import org.example.kb.eval.EvalReport;
import org.example.kb.eval.EvalRunner;
import org.example.kb.index.IndexMaintenanceService;
import org.example.kb.ops.BackupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Dispatch for {@code --kb.mode=batch|rebuild-index|backup|eval|stdio}. Web mode
 * (serve) never enters this class.
 */
@Component
public class ModeRunner {

    private static final Logger log = LoggerFactory.getLogger(ModeRunner.class);

    private final JobLauncher jobLauncher;
    private final Job ingestJob;
    private final KbProperties properties;
    private final IndexMaintenanceService maintenance;
    private final BackupService backupService;
    private final EvalRunner evalRunner;
    private final CountDownLatch stopLatch = new CountDownLatch(1);

    public ModeRunner(JobLauncher jobLauncher, @Qualifier("ingestJob") Job ingestJob,
            KbProperties properties, IndexMaintenanceService maintenance, BackupService backupService,
            EvalRunner evalRunner) {
        this.jobLauncher = jobLauncher;
        this.ingestJob = ingestJob;
        this.properties = properties;
        this.maintenance = maintenance;
        this.backupService = backupService;
        this.evalRunner = evalRunner;
    }

    public int run(String mode) {
        try {
            return switch (mode) {
                case "batch" -> runBatch();
                case "rebuild-index" -> runRebuild();
                case "backup" -> runBackup();
                case "eval" -> runEval();
                case "stdio" -> {
                    log.info("MCP stdio mode active");
                    stopLatch.await();
                    yield 0;
                }
                default -> {
                    log.warn("Unknown mode '{}', nothing to do", mode);
                    yield 0;
                }
            };
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 130;
        } catch (Exception e) {
            log.error("Mode '{}' failed: {}", mode, e.getMessage(), e);
            return 1;
        }
    }

    private int runBatch() throws Exception {
        JobParametersBuilder parameters = new JobParametersBuilder()
                .addLong("run.id", System.currentTimeMillis())
                .addString("fullRescan", Boolean.toString(properties.isFullRescan()));
        if (properties.getSource() != null && !properties.getSource().isBlank()) {
            parameters.addString("source", properties.getSource());
        }
        log.info("Starting job '{}' (source={}, fullRescan={})",
                ingestJob.getName(), properties.getSource(), properties.isFullRescan());
        JobExecution execution = jobLauncher.run(ingestJob, parameters.toJobParameters());
        log.info("Job '{}' finished with status {} (exit={})",
                ingestJob.getName(), execution.getStatus(), execution.getExitStatus().getExitCode());
        return execution.getStatus().isUnsuccessful() ? 1 : 0;
    }

    private int runRebuild() throws Exception {
        long chunks = maintenance.rebuild();
        log.info("Lucene index rebuilt from Derby ({} chunks)", chunks);
        return 0;
    }

    private int runBackup() throws Exception {
        String target = backupService.backup(properties.getBackupDir());
        log.info("Derby backup written to {}", target);
        return 0;
    }

    private int runEval() throws Exception {
        Path file = Path.of(properties.getEval().getFile()).toAbsolutePath().normalize();
        EvalReport report = evalRunner.runAndWrite(file);
        log.info("Eval ({}): {} questions ({} valid, {} invalid), Recall@{}={}, MRR@{}={}, p95={} ms",
                report.mode(), report.totalQuestions(), report.validQuestions(),
                report.invalidQuestions(),
                report.topK(), String.format(java.util.Locale.ROOT, "%.3f", report.recallAtK()),
                report.topK(), String.format(java.util.Locale.ROOT, "%.3f", report.mrrAtK()),
                report.p95LatencyMs());
        return report.invalidQuestions() > 0 ? 2 : 0;
    }
}
