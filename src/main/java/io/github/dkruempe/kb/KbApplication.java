package io.github.dkruempe.kb;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import io.github.dkruempe.kb.config.KbRuntime;
import io.github.dkruempe.kb.config.KbInstanceLockException;
import io.github.dkruempe.kb.config.ModeRunner;
import io.github.dkruempe.kb.eval.PiSampleReport;
import io.github.dkruempe.kb.onboarding.OnboardingCli;
import io.github.dkruempe.kb.ops.BackupRestoreCli;
import io.github.dkruempe.kb.ops.ImportCli;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
@ConfigurationPropertiesScan
public class KbApplication {

    public static void main(String[] args) throws IOException {
        String mode = KbRuntime.resolveMode(args);
        Optional<String> modeError = KbRuntime.validateMode(mode);
        if (modeError.isPresent()) {
            printModeError(modeError.get());
            System.exit(2);
            return;
        }

        Optional<String> stdioError = KbRuntime.validateStdio(mode, KbRuntime.resolveTransport(args));
        if (stdioError.isPresent()) {
            System.err.println(stdioError.get());
            System.err.println("Example: java -jar kb.jar --kb.mode=stdio --kb.mcp.transport=stdio");
            System.exit(2);
            return;
        }

        // Offline, lock-free version query for installers and the CLI. BuildInfo
        // reads the Jar manifest; no Spring, Derby or lock is involved.
        if ("version".equals(mode)) {
            System.out.println(java.util.Optional
                    .ofNullable(io.github.dkruempe.kb.config.BuildInfo.version()).orElse("dev"));
            System.exit(0);
            return;
        }

        // The import swap must happen before Spring (and Derby) opens the DB. It
        // takes the same instance lock as serve, so a running service is refused.
        if (ImportCli.isOfflineMode(mode)) {
            if (!KbRuntime.isDerbyUrl(KbRuntime.resolveDbUrl(args))) {
                System.err.println("apply-import: only Derby bundles are supported; "
                        + "KB_DB_URL is not a Derby URL");
                System.exit(2);
                return;
            }
            System.exit(ImportCli.apply(Path.of(KbRuntime.resolveHome(args)), System.out));
            return;
        }

        // restore/verify-backup are also pre-Spring: restore must not open Derby
        // before it replaces the database directory.
        if (BackupRestoreCli.isOfflineMode(mode)) {
            String source = KbRuntime.resolveRestoreFrom(args);
            Path bundle = source == null || source.isBlank() ? null : Path.of(source);
            System.exit(BackupRestoreCli.run(mode, Path.of(KbRuntime.resolveHome(args)), bundle,
                    KbRuntime.resolveDeepVerify(args), System.out));
            return;
        }

        // Onboarding is deliberately dispatched before Spring: it must not require
        // Derby, and probe must also work while serve holds the instance lock.
        if (OnboardingCli.isOfflineMode(mode)) {
            System.exit(runOfflineMode(mode, args));
            return;
        }

        // pi-report is file-in/report-out: no Spring, no database, no search and
        // no instance lock, so it also works while serve is running.
        if ("pi-report".equals(mode)) {
            System.exit(runPiReport(args));
            return;
        }

        try {
            KbRuntime.prepare(args);
        } catch (KbInstanceLockException e) {
            System.err.println(e.getMessage());
            System.exit(2);
            return;
        }

        WebApplicationType webType = KbRuntime.isWebMode(mode) ? WebApplicationType.SERVLET
                : WebApplicationType.NONE;

        ConfigurableApplicationContext context;
        try {
            context = new SpringApplicationBuilder(KbApplication.class)
                    .web(webType)
                    .initializers(applicationContext -> {
                        if (KbRuntime.isWebMode(mode)) {
                            io.github.dkruempe.kb.mcp.McpExposureGuard.validate(
                                    applicationContext.getEnvironment());
                        }
                    })
                    .run(args);
        } catch (RuntimeException e) {
            // A failed startup must not leave non-daemon transport/ONNX threads
            // alive. The context is already closed by Spring; keep the full
            // exception for field diagnosis and exit explicitly.
            System.err.println("kb: startup failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
            return;
        }

        if (!KbRuntime.isWebMode(mode)) {
            int exitCode = context.getBean(ModeRunner.class).run(mode);
            int code = SpringApplication.exit(context, () -> exitCode);
            System.exit(code);
        }
    }

    private static int runOfflineMode(String mode, String[] args) {
        Path home = Path.of(KbRuntime.resolveHome(args));
        String host = KbRuntime.resolveMcpHost(args);
        int port = Optional.ofNullable(KbRuntime.resolveMcpPort(args)).orElse(8080);
        String token = KbRuntime.resolveMcpToken(args);
        String mcpPath = KbRuntime.resolveMcpPath(args);
        return switch (mode) {
            case "init" -> OnboardingCli.init(home, host, port, mcpPath, System.out);
            case "connect" -> OnboardingCli.connect(host, port, token, home, mcpPath, System.out);
            case "probe" -> OnboardingCli.probe(host, port, System.out);
            default -> 2;
        };
    }

    /** File-to-report mode; deliberately lock-free and independent of Spring/Derby. */
    private static int runPiReport(String[] args) {
        String labels = KbRuntime.resolvePiLabels(args);
        if (labels == null || labels.isBlank()) {
            System.out.println("pi-report: kb.eval.pi-labels is not set; no report written");
            return 2;
        }
        try {
            PiSampleReport.runOffline(Path.of(KbRuntime.resolveHome(args)), Path.of(labels),
                    System.out);
            return 0;
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("pi-report: error: " + e.getMessage());
            return 1;
        }
    }

    private static void printModeError(String message) {
        System.err.println(message);
        System.err.println("Usage: java -jar kb.jar --kb.mode=<mode>");
        System.err.println("Modes: " + String.join(", ", KbRuntime.knownModes()));
        System.err.println("Preflight: --kb.mode=preflight|preview [--kb.source=<name>] "
                + "[--kb.limit=5] [--kb.preview-chunks=3]");
        System.err.println("Example: java -jar kb.jar --kb.mode=status");
    }
}
