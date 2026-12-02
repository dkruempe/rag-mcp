package io.github.dkruempe.kb.web;

import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/**
 * Serves the hand-written {@code /assets} files and gives the web app manifest
 * its registered media type.
 *
 * <p>Spring's {@code MediaTypeFactory} has no mapping for the
 * {@code .webmanifest} extension, so the default static resource handler would
 * send it as {@code application/octet-stream}. Browsers expect
 * {@code application/manifest+json}; the extension map only overrides that one
 * type and leaves every other asset on the framework default.</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class StaticAssetConfiguration {

    private static final MediaType WEB_APP_MANIFEST =
            MediaType.parseMediaType("application/manifest+json");

    @Bean
    ResourceHttpRequestHandler staticAssetHandler() {
        ResourceHttpRequestHandler handler = new ResourceHttpRequestHandler();
        handler.setLocations(List.of(new ClassPathResource("static/assets/")));
        handler.setMediaTypes(Map.of("webmanifest", WEB_APP_MANIFEST));
        return handler;
    }

    @Bean
    SimpleUrlHandlerMapping staticAssetMapping(ResourceHttpRequestHandler staticAssetHandler) {
        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setOrder(Ordered.LOWEST_PRECEDENCE - 2);
        mapping.setUrlMap(Map.of("/assets/**", staticAssetHandler));
        return mapping;
    }
}
