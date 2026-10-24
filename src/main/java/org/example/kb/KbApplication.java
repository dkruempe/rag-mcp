package org.example.kb;

import java.io.IOException;
import java.util.Optional;

import org.example.kb.config.KbRuntime;
import org.example.kb.config.KbInstanceLockException;
import org.example.kb.config.ModeRunner;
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

        try {
            KbRuntime.prepare(args);
        } catch (KbInstanceLockException e) {
            System.err.println(e.getMessage());
            System.exit(2);
            return;
        }

        WebApplicationType webType = KbRuntime.isWebMode(mode) ? WebApplicationType.SERVLET
                : WebApplicationType.NONE;

        ConfigurableApplicationContext context = new SpringApplicationBuilder(KbApplication.class)
                .web(webType)
                .run(args);

        if (!KbRuntime.isWebMode(mode)) {
            int exitCode = context.getBean(ModeRunner.class).run(mode);
            int code = SpringApplication.exit(context, () -> exitCode);
            System.exit(code);
        }
    }

    private static void printModeError(String message) {
        System.err.println(message);
        System.err.println("Usage: java -jar kb.jar --kb.mode=<mode>");
        System.err.println("Modes: " + String.join(", ", KbRuntime.knownModes()));
        System.err.println("Example: java -jar kb.jar --kb.mode=status");
    }
}
