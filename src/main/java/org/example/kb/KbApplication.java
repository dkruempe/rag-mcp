package org.example.kb;

import java.io.IOException;

import org.example.kb.config.KbRuntime;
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
        KbRuntime.prepare(args);
        String mode = KbRuntime.resolveMode(args);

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
}
